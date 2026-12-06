package com.projetweb.webapp.recherche;

import java.util.*;

/**
 * Espace sémantique latent (LSA) calculé localement sur le corpus du laboratoire : la matrice termes × unités
 * (passages et fiches titre-résumé), pondérée TF-IDF, est réduite par une décomposition en valeurs singulières
 * tronquée (SVD randomisée, Halko et al. 2011). Deux textes proches par le sens partagent des directions de cet
 * espace même sans mot commun. Les concepts du lexique (identiques en français et en anglais) relient les deux
 * langues. Les nouvelles unités sont « repliées » (fold-in) dans l'espace existant ; la réindexation recalcule tout.
 */
public final class EspaceSemantique {

    private final Map<String, Integer> vocabulaire;
    private final double[] idf;
    /** U_k : une ligne par terme, k colonnes. */
    private final float[][] u;
    private final int k;

    private EspaceSemantique(Map<String, Integer> vocabulaire, double[] idf, float[][] u, int k) {
        this.vocabulaire = vocabulaire; this.idf = idf; this.u = u; this.k = k;
    }

    public int dimensions() { return k; }
    public int tailleVocabulaire() { return vocabulaire.size(); }

    public double idf(String terme) {
        Integer i = vocabulaire.get(terme);
        return i == null ? 0 : idf[i];
    }

    /** Construit l'espace à partir des sacs de mots des unités (terme → fréquence). */
    public static EspaceSemantique construire(List<Map<String, Double>> unites, int dimensions, long graine) {
        Map<String, Integer> voc = new HashMap<>();
        Map<String, Integer> df = new HashMap<>();
        for (Map<String, Double> sac : unites) for (String t : sac.keySet()) df.merge(t, 1, Integer::sum);
        // Termes présents dans au moins deux unités (les hapax n'apportent rien à la réduction)
        df.forEach((t, n) -> { if (n >= 2 || unites.size() < 20) voc.put(t, voc.size()); });
        int m = voc.size(), n = unites.size();
        double[] idf = new double[m];
        df.forEach((t, c) -> { Integer i = voc.get(t); if (i != null) idf[i] = Math.log(1.0 + (double) n / c); });
        if (m < 2 || n < 3) return new EspaceSemantique(voc, idf, new float[m][0], 0);

        // Colonnes creuses de A (TF-IDF sous-linéaire, normalisées)
        int[][] colIdx = new int[n][];
        double[][] colVal = new double[n][];
        for (int j = 0; j < n; j++) {
            List<int[]> idx = new ArrayList<>();
            List<Double> val = new ArrayList<>();
            double norme = 0;
            for (var e : unites.get(j).entrySet()) {
                Integer i = voc.get(e.getKey());
                if (i == null) continue;
                double w = (1 + Math.log(e.getValue())) * idf[i];
                idx.add(new int[]{i}); val.add(w); norme += w * w;
            }
            norme = Math.sqrt(norme);
            colIdx[j] = new int[idx.size()];
            colVal[j] = new double[idx.size()];
            for (int x = 0; x < idx.size(); x++) { colIdx[j][x] = idx.get(x)[0]; colVal[j][x] = norme == 0 ? 0 : val.get(x) / norme; }
        }

        int kk = Math.max(2, Math.min(dimensions, Math.min(m, n) - 1));
        int l = Math.min(Math.min(m, n), kk + 10);
        Random rnd = new Random(graine);
        // Y = A Ω
        double[][] omega = new double[n][l];
        for (double[] r : omega) for (int c = 0; c < l; c++) r[c] = rnd.nextGaussian();
        double[][] y = produitA(colIdx, colVal, m, omega, l);
        orthonormaliser(y);
        for (int it = 0; it < 2; it++) {                 // itérations de puissance
            double[][] z = produitAt(colIdx, colVal, n, y, l);
            orthonormaliser(z);
            y = produitA(colIdx, colVal, m, z, l);
            orthonormaliser(y);
        }
        // B = Qᵀ A (l × n), puis C = B Bᵀ (l × l)
        double[][] b = new double[l][n];
        for (int j = 0; j < n; j++)
            for (int x = 0; x < colIdx[j].length; x++) {
                int i = colIdx[j][x]; double v = colVal[j][x];
                for (int c = 0; c < l; c++) b[c][j] += y[i][c] * v;
            }
        double[][] cMat = new double[l][l];
        for (int a = 0; a < l; a++) for (int c = a; c < l; c++) {
            double s = 0; for (int j = 0; j < n; j++) s += b[a][j] * b[c][j];
            cMat[a][c] = s; cMat[c][a] = s;
        }
        double[][] vecteurs = new double[l][l];
        double[] valeurs = jacobi(cMat, vecteurs);
        Integer[] ordre = new Integer[l];
        for (int i = 0; i < l; i++) ordre[i] = i;
        Arrays.sort(ordre, (p, q) -> Double.compare(valeurs[q], valeurs[p]));
        kk = Math.min(kk, l);
        // U = Q W_k
        float[][] u = new float[m][kk];
        for (int i = 0; i < m; i++)
            for (int c = 0; c < kk; c++) {
                double s = 0; int col = ordre[c];
                for (int a = 0; a < l; a++) s += y[i][a] * vecteurs[a][col];
                u[i][c] = (float) s;
            }
        return new EspaceSemantique(voc, idf, u, kk);
    }

    /** Projection normalisée d'un sac de mots dans l'espace : Uᵀ a. */
    public float[] projeter(Map<String, Double> sac) {
        float[] v = new float[k];
        if (k == 0) return v;
        double norme = 0;
        Map<Integer, Double> poids = new HashMap<>();
        for (var e : sac.entrySet()) {
            Integer i = vocabulaire.get(e.getKey());
            if (i == null || e.getValue() <= 0) continue;
            double w = (1 + Math.log(e.getValue())) * idf[i];
            poids.merge(i, w, Double::sum);
        }
        for (double w : poids.values()) norme += w * w;
        norme = Math.sqrt(norme);
        if (norme == 0) return v;
        for (var e : poids.entrySet()) {
            float w = (float) (e.getValue() / norme);
            float[] ligne = u[e.getKey()];
            for (int c = 0; c < k; c++) v[c] += ligne[c] * w;
        }
        return normaliser(v);
    }

    public static float[] normaliser(float[] v) {
        double s = 0; for (float x : v) s += x * x;
        s = Math.sqrt(s);
        if (s > 0) for (int i = 0; i < v.length; i++) v[i] /= (float) s;
        return v;
    }

    public static double cosinus(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return 0;
        double s = 0; for (int i = 0; i < a.length; i++) s += a[i] * b[i];
        return s;
    }

    // ── Algèbre linéaire ────────────────────────────────────────────
    private static double[][] produitA(int[][] ci, double[][] cv, int m, double[][] x, int l) {
        double[][] r = new double[m][l];
        for (int j = 0; j < ci.length; j++)
            for (int t = 0; t < ci[j].length; t++) {
                double v = cv[j][t]; double[] ri = r[ci[j][t]]; double[] xj = x[j];
                for (int c = 0; c < l; c++) ri[c] += v * xj[c];
            }
        return r;
    }

    private static double[][] produitAt(int[][] ci, double[][] cv, int n, double[][] y, int l) {
        double[][] r = new double[n][l];
        for (int j = 0; j < n; j++)
            for (int t = 0; t < ci[j].length; t++) {
                double v = cv[j][t]; double[] yi = y[ci[j][t]];
                for (int c = 0; c < l; c++) r[j][c] += v * yi[c];
            }
        return r;
    }

    /** Gram-Schmidt modifié sur les colonnes. */
    private static void orthonormaliser(double[][] a) {
        int rows = a.length, cols = a[0].length;
        for (int c = 0; c < cols; c++) {
            for (int p = 0; p < c; p++) {
                double d = 0; for (int i = 0; i < rows; i++) d += a[i][c] * a[i][p];
                for (int i = 0; i < rows; i++) a[i][c] -= d * a[i][p];
            }
            double s = 0; for (int i = 0; i < rows; i++) s += a[i][c] * a[i][c];
            s = Math.sqrt(s);
            if (s < 1e-12) { for (int i = 0; i < rows; i++) a[i][c] = 0; continue; }
            for (int i = 0; i < rows; i++) a[i][c] /= s;
        }
    }

    /** Valeurs et vecteurs propres d'une matrice symétrique (méthode de Jacobi cyclique). */
    static double[] jacobi(double[][] a0, double[][] v) {
        int n = a0.length;
        double[][] a = new double[n][];
        for (int i = 0; i < n; i++) { a[i] = a0[i].clone(); Arrays.fill(v[i], 0); v[i][i] = 1; }
        for (int balayage = 0; balayage < 60; balayage++) {
            double off = 0;
            for (int p = 0; p < n; p++) for (int q = p + 1; q < n; q++) off += a[p][q] * a[p][q];
            if (off < 1e-18) break;
            for (int p = 0; p < n; p++)
                for (int q = p + 1; q < n; q++) {
                    if (Math.abs(a[p][q]) < 1e-15) continue;
                    double theta = (a[q][q] - a[p][p]) / (2 * a[p][q]);
                    double t = Math.signum(theta) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
                    if (theta == 0) t = 1;
                    double c = 1 / Math.sqrt(t * t + 1), s = t * c;
                    for (int r = 0; r < n; r++) {
                        double arp = a[r][p], arq = a[r][q];
                        a[r][p] = c * arp - s * arq; a[r][q] = s * arp + c * arq;
                    }
                    for (int r = 0; r < n; r++) {
                        double apr = a[p][r], aqr = a[q][r];
                        a[p][r] = c * apr - s * aqr; a[q][r] = s * apr + c * aqr;
                    }
                    for (int r = 0; r < n; r++) {
                        double vrp = v[r][p], vrq = v[r][q];
                        v[r][p] = c * vrp - s * vrq; v[r][q] = s * vrp + c * vrq;
                    }
                }
        }
        double[] d = new double[n];
        for (int i = 0; i < n; i++) d[i] = a[i][i];
        return d;
    }
}

package com.projetweb.webapp.recherche;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.io.RandomAccessStreamCache;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xwpf.usermodel.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extraction du texte (§25.2) et des métadonnées (§25.3), entièrement locale :
 * PDF natif page par page (PDFBox), DOCX (Apache POI), OCR facultatif par Tesseract s'il est installé sur le serveur.
 * Nettoyage : en-têtes et pieds de page répétés, numéros de page, mots coupés, normalisation Unicode,
 * bibliographie mise à part.
 */
public final class Extracteur {
    private Extracteur() {}

    /** Texte d'une page et, pour la première page, le texte écrit dans la plus grande police (titre probable). */
    public record Page(int numero, String texte) {}
    public record Brut(List<Page> pages, String titrePolice, String titreInfo, String auteurInfo, boolean ocr) {}
    public record Section(String titre, int pageDebut, List<Ligne> lignes, boolean bibliographie) {}
    public record Ligne(int page, String texte) {}

    public static class ExtractionException extends RuntimeException {
        public ExtractionException(String m) { super(m); }
        public ExtractionException(String m, Throwable t) { super(m, t); }
    }

    // ── 1. Lecture du fichier ────────────────────────────────────────
    public static Brut lire(Path fichier, String contentType, int seuilOcr) {
        if ("application/pdf".equals(contentType)) return lirePdf(fichier, seuilOcr);
        return lireDocx(fichier);
    }

    static Brut lirePdf(Path fichier, int seuilOcr) {
        // Mémoire bornée : au-delà de 64 Mo, PDFBox travaille sur fichiers temporaires (PDF piégé, §30.2)
        RandomAccessStreamCache.StreamCacheCreateFunction cache = MemoryUsageSetting.setupMixed(64L * 1024 * 1024).streamCache;
        try (PDDocument pdf = Loader.loadPDF(fichier.toFile(), null, null, null, cache)) {
            if (pdf.isEncrypted() && !pdf.getCurrentAccessPermission().canExtractContent())
                throw new ExtractionException("PDF protégé : l'extraction du texte est interdite par le document.");
            List<Page> pages = new ArrayList<>();
            PDFTextStripper s = new PDFTextStripper();
            s.setSortByPosition(false); // l'ordre du flux respecte la lecture en colonnes des articles
            s.setAddMoreFormatting(true);
            int n = pdf.getNumberOfPages();
            long total = 0;
            for (int p = 1; p <= n; p++) {
                s.setStartPage(p); s.setEndPage(p);
                String t = s.getText(pdf);
                total += t.replaceAll("\\s", "").length();
                pages.add(new Page(p, t));
            }
            String titrePolice = n > 0 ? titreParPolice(pdf) : null;
            var info = pdf.getDocumentInformation();
            boolean ocr = false;
            if (n > 0 && total / n < seuilOcr) {
                List<Page> o = ocr(pdf);
                if (o != null) { pages = o; ocr = true; }
                else throw new ExtractionException("Document scanné (" + (total / n) + " caractères par page en moyenne) : "
                        + "OCR nécessaire, mais Tesseract n'est pas installé sur le serveur (paquets tesseract-ocr, -fra, -eng).");
            }
            return new Brut(pages, titrePolice, info == null ? null : info.getTitle(), info == null ? null : info.getAuthor(), ocr);
        } catch (InvalidPasswordException e) {
            throw new ExtractionException("PDF protégé par mot de passe : impossible de l'ouvrir.");
        } catch (IOException e) {
            throw new ExtractionException("Fichier PDF corrompu ou illisible (" + e.getMessage() + ").", e);
        }
    }

    /** Ligne(s) de la première page écrite(s) dans la plus grande police : le titre dans la quasi-totalité des articles. */
    static String titreParPolice(PDDocument pdf) throws IOException {
        Map<Float, StringBuilder> parTaille = new LinkedHashMap<>();
        PDFTextStripper s = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> pos) {
                if (pos.isEmpty() || text.isBlank()) return;
                float taille = Math.round(pos.get(0).getFontSizeInPt() * 2) / 2f;
                parTaille.computeIfAbsent(taille, k -> new StringBuilder()).append(text).append(' ');
            }
        };
        s.setStartPage(1); s.setEndPage(1);
        s.getText(pdf);
        return parTaille.entrySet().stream()
                .filter(e -> e.getValue().toString().trim().length() >= 10)
                .max(Map.Entry.comparingByKey())
                .map(e -> e.getValue().toString().replaceAll("\\s+", " ").trim())
                .filter(t -> t.length() <= 400).orElse(null);
    }

    /** OCR local (français + anglais) si Tesseract est disponible ; sinon null. */
    static List<Page> ocr(PDDocument pdf) {
        if (!commandeDisponible("tesseract")) return null;
        try {
            PDFRenderer r = new PDFRenderer(pdf);
            List<Page> pages = new ArrayList<>();
            for (int p = 0; p < pdf.getNumberOfPages(); p++) {
                BufferedImage img = r.renderImageWithDPI(p, 250);
                Path png = Files.createTempFile("ocr", ".png");
                try {
                    ImageIO.write(img, "png", png.toFile());
                    Process pr = new ProcessBuilder("tesseract", png.toString(), "stdout", "-l", "fra+eng").redirectErrorStream(false).start();
                    String t = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    if (!pr.waitFor(120, TimeUnit.SECONDS)) { pr.destroyForcibly(); throw new ExtractionException("OCR trop long (page " + (p + 1) + ")."); }
                    pages.add(new Page(p + 1, t));
                } finally { Files.deleteIfExists(png); }
            }
            if (pages.stream().mapToInt(x -> x.texte().trim().length()).sum() < 50) throw new ExtractionException("OCR illisible : aucun texte reconnu.");
            return pages;
        } catch (IOException e) {
            throw new ExtractionException("Échec de l'OCR : " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ExtractionException("OCR interrompu.");
        }
    }

    static boolean commandeDisponible(String cmd) {
        try {
            Process p = new ProcessBuilder(cmd, "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) { return false; }
    }

    /** DOCX : paragraphes, sauts de page explicites ; à défaut, une « page » toutes les 450 mots. */
    static Brut lireDocx(Path fichier) {
        try (InputStream in = Files.newInputStream(fichier); XWPFDocument d = new XWPFDocument(in)) {
            List<Page> pages = new ArrayList<>();
            StringBuilder cur = new StringBuilder();
            int mots = 0;
            String titre = null;
            for (IBodyElement el : d.getBodyElements()) {
                String t;
                boolean saut = false;
                if (el instanceof XWPFParagraph p) {
                    t = p.getText();
                    saut = p.isPageBreak() || p.getRuns().stream().anyMatch(r -> r.getCTR().toString().contains("w:br w:type=\"page\""));
                    if (titre == null && !t.isBlank() && p.getStyle() != null && p.getStyle().toLowerCase().contains("title")) titre = t.trim();
                } else if (el instanceof XWPFTable tb) {
                    t = tb.getText();
                } else continue;
                if (saut && cur.length() > 0) { pages.add(new Page(pages.size() + 1, cur.toString())); cur.setLength(0); mots = 0; }
                cur.append(t).append('\n');
                mots += t.split("\\s+").length;
                if (mots > 450) { pages.add(new Page(pages.size() + 1, cur.toString())); cur.setLength(0); mots = 0; }
            }
            if (cur.length() > 0) pages.add(new Page(pages.size() + 1, cur.toString()));
            var props = d.getProperties().getCoreProperties();
            return new Brut(pages, titre, props.getTitle(), props.getCreator(), false);
        } catch (IOException | org.apache.poi.EmptyFileException e) {
            throw new ExtractionException("Fichier DOCX corrompu ou illisible.", e);
        }
    }

    // ── 2. Nettoyage ─────────────────────────────────────────────────
    private static final Pattern NUM_PAGE = Pattern.compile("^(page\\s*)?\\d{1,4}(\\s*(/|sur|of)\\s*\\d{1,4})?$", Pattern.CASE_INSENSITIVE);

    /** Lignes nettoyées, page par page : en-têtes et pieds répétés retirés, numéros de page retirés, césures recollées. */
    public static List<Ligne> nettoyer(List<Page> pages) {
        List<List<String>> lignesParPage = new ArrayList<>();
        for (Page p : pages) {
            List<String> l = new ArrayList<>();
            for (String s : Analyse.normaliserUnicode(p.texte()).split("\\r?\\n")) {
                String t = s.replaceAll("[ \\t]+", " ").trim();
                if (!t.isEmpty()) l.add(t);
            }
            lignesParPage.add(l);
        }
        // En-têtes / pieds : lignes (chiffres masqués) présentes en haut ou en bas d'au moins la moitié des pages
        Set<String> repetees = new HashSet<>();
        if (pages.size() >= 3) {
            Map<String, Integer> compte = new HashMap<>();
            for (List<String> l : lignesParPage) {
                Set<String> vues = new HashSet<>();
                for (int i = 0; i < l.size(); i++) if (i < 2 || i >= l.size() - 2) vues.add(masque(l.get(i)));
                vues.forEach(v -> compte.merge(v, 1, Integer::sum));
            }
            compte.forEach((k, v) -> { if (v >= Math.max(3, pages.size() / 2) && k.length() < 150) repetees.add(k); });
        }
        List<Ligne> r = new ArrayList<>();
        for (int pi = 0; pi < lignesParPage.size(); pi++) {
            int num = pages.get(pi).numero();
            List<String> l = lignesParPage.get(pi);
            for (int i = 0; i < l.size(); i++) {
                String t = l.get(i);
                boolean bord = i < 2 || i >= l.size() - 2;
                if (bord && (repetees.contains(masque(t)) || NUM_PAGE.matcher(t).matches())) continue;
                // Mot coupé en fin de ligne : « classi-  fication » → « classification »
                if (!r.isEmpty()) {
                    Ligne prec = r.get(r.size() - 1);
                    if (prec.texte().matches(".*\\p{L}-$") && t.matches("^\\p{Ll}.*")) {
                        r.set(r.size() - 1, new Ligne(prec.page(), prec.texte().substring(0, prec.texte().length() - 1) + t));
                        continue;
                    }
                }
                r.add(new Ligne(num, t));
            }
        }
        return r;
    }

    private static String masque(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("\\d+", "#").replaceAll("\\s+", " "); }

    // ── 3. Sections et bibliographie ─────────────────────────────────
    private static final Pattern TITRE_BIBLIO = Pattern.compile("^(\\d+\\.?\\s*)?(references|r[ée]f[ée]rences( bibliographiques)?|bibliograph(y|ie)|works cited|webographie)\\s*:?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern TITRE_ANNEXE = Pattern.compile("^(annexe|appendix|appendices)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern TITRE_NUMEROTE = Pattern.compile("^((\\d+(\\.\\d+){0,3}\\.?)|([IVX]+\\.)|(chapitre|chapter)\\s+\\d+\\s*[:.-]?)\\s+\\p{Lu}[^.!?]{2,90}$");
    private static final Pattern TITRE_CONNU = Pattern.compile("^(abstract|r[ée]sum[ée]|introduction|introduction g[ée]n[ée]rale|conclusions?|conclusion g[ée]n[ée]rale|related work|state of the art|[ée]tat de l'art|methodology|m[ée]thodologie|experiments?|exp[ée]rimentations?|results|r[ée]sultats|discussion|acknowledg(e)?ments|remerciements|keywords|mots[- ]cl[ée]s)\\s*:?$", Pattern.CASE_INSENSITIVE);

    public static boolean estTitre(String t) {
        if (t.length() > 100) return false;
        if (TITRE_NUMEROTE.matcher(t).matches() || TITRE_CONNU.matcher(t).matches() || TITRE_BIBLIO.matcher(t).matches()) return true;
        return t.length() >= 6 && t.length() <= 70 && t.equals(t.toUpperCase(Locale.ROOT)) && t.matches(".*\\p{Lu}{3,}.*") && !t.matches(".*\\d{3,}.*");
    }

    public static List<Section> sections(List<Ligne> lignes) {
        List<Section> r = new ArrayList<>();
        String titre = "Début du document";
        int debut = lignes.isEmpty() ? 1 : lignes.get(0).page();
        boolean biblio = false;
        List<Ligne> cur = new ArrayList<>();
        for (Ligne l : lignes) {
            if (estTitre(l.texte())) {
                if (!cur.isEmpty()) r.add(new Section(titre, debut, cur, biblio));
                cur = new ArrayList<>();
                titre = l.texte();
                debut = l.page();
                if (TITRE_BIBLIO.matcher(l.texte()).matches()) biblio = true;
                else if (TITRE_ANNEXE.matcher(l.texte()).matches()) biblio = false;
                else if (biblio && TITRE_NUMEROTE.matcher(l.texte()).matches() && !l.texte().matches("^\\d+\\.?\\s.*")) biblio = false;
                continue;
            }
            cur.add(l);
        }
        if (!cur.isEmpty()) r.add(new Section(titre, debut, cur, biblio));
        return r;
    }

    // ── 4. Métadonnées ───────────────────────────────────────────────
    private static final Pattern DOI = Pattern.compile("\\b(10\\.\\d{4,9}/[^\\s\"<>,;]+[^\\s\"<>,;.)])", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANNEE = Pattern.compile("\\b(19[89]\\d|20[0-4]\\d)\\b");

    public static String doi(String texte) {
        Matcher m = DOI.matcher(texte);
        return m.find() ? m.group(1) : null;
    }

    /** Année la plus fréquente parmi les premières pages (date de publication probable). */
    public static Integer annee(String debut) {
        Map<Integer, Integer> c = new HashMap<>();
        Matcher m = ANNEE.matcher(debut);
        while (m.find()) c.merge(Integer.parseInt(m.group(1)), 1, Integer::sum);
        return c.entrySet().stream().max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).orElse(null);
    }

    /** Résumé de l'auteur : texte qui suit « Abstract » ou « Résumé » jusqu'aux mots-clés ou à l'introduction. */
    public static Map<String, String> resumesAuteur(List<Section> sections, List<Ligne> lignes) {
        Map<String, String> r = new LinkedHashMap<>();
        for (Section s : sections) {
            String t = s.titre().toLowerCase(Locale.ROOT).replace(":", "").trim();
            String lang = t.equals("abstract") ? Analyse.EN : t.matches("r[ée]sum[ée]") ? Analyse.FR : null;
            if (lang == null || r.containsKey(lang)) continue;
            String texte = joindre(s.lignes()).replaceAll("(?i)\\s*(keywords|key words|index terms|mots[- ]cl[ée]s)\\s*[:—-].*$", "").trim();
            if (texte.length() > 80) r.put(lang, Analyse.tronquer(texte, 6000));
        }
        // « Abstract— texte » sur la même ligne (format IEEE)
        if (r.isEmpty()) {
            String debut = joindre(lignes.subList(0, Math.min(lignes.size(), 120)));
            Matcher m = Pattern.compile("(?i)\\b(abstract|r[ée]sum[ée])\\s*[:—.-]\\s*(.{80,4000}?)(?=\\s*(keywords|key words|index terms|mots[- ]cl[ée]s|1\\.?\\s+introduction|introduction\\b)|$)").matcher(debut);
            if (m.find()) r.put(m.group(1).toLowerCase(Locale.ROOT).startsWith("abs") ? Analyse.EN : Analyse.FR, m.group(2).trim());
        }
        return r;
    }

    /** Mots-clés de l'auteur (« Keywords: », « Index Terms— », « Mots-clés : »). */
    public static List<String> motsClesAuteur(List<Ligne> lignes) {
        String debut = joindre(lignes.subList(0, Math.min(lignes.size(), 200)));
        Matcher m = Pattern.compile("(?i)\\b(keywords|key words|index terms|mots[- ]cl[ée]s)\\s*[:—.-]\\s*(.{3,600}?)(?=\\s*(\\d+\\.?\\s+)?(introduction|abstract|r[ée]sum[ée])\\b|\\.\\s+\\p{Lu}|$)").matcher(debut);
        List<String> r = new ArrayList<>();
        while (m.find() && r.size() < 15) {
            for (String k : m.group(2).split("\\s*[;,·•]\\s*")) {
                String t = k.replaceAll("[.\\s]+$", "").trim();
                if (t.length() >= 2 && t.length() <= 80 && r.stream().noneMatch(x -> x.equalsIgnoreCase(t))) r.add(t);
            }
        }
        return r;
    }

    /** Table des matières des thèses : lignes « Titre ....... 12 » des premières pages. */
    public static String tableMatieres(List<Ligne> lignes) {
        Pattern p = Pattern.compile("^(.{3,120}?)\\s*(\\.\\s?){3,}\\s*(\\d{1,3})$");
        StringBuilder sb = new StringBuilder();
        for (Ligne l : lignes) {
            if (l.page() > 15) break;
            Matcher m = p.matcher(l.texte());
            if (m.matches() && sb.length() < 3800) sb.append(m.group(1).trim()).append(" — p. ").append(m.group(3)).append('\n');
        }
        return sb.length() == 0 ? null : sb.toString().trim();
    }

    public static String joindre(List<Ligne> lignes) {
        StringBuilder sb = new StringBuilder();
        for (Ligne l : lignes) sb.append(l.texte()).append(' ');
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    // ── 5. Découpage en passages (§25.6) ─────────────────────────────
    public record Morceau(int pageDebut, int pageFin, String section, String texte, boolean bibliographie) {}

    /** Passages de `taille` mots avec un chevauchement de `chevauchementPct` %, sans traverser les sections. */
    public static List<Morceau> passages(List<Section> sections, int taille, int chevauchementPct) {
        List<Morceau> r = new ArrayList<>();
        int pas = Math.max(20, taille - taille * chevauchementPct / 100);
        for (Section s : sections) {
            List<String> mots = new ArrayList<>();
            List<Integer> pagesMots = new ArrayList<>();
            for (Ligne l : s.lignes())
                for (String w : l.texte().split("\\s+")) if (!w.isBlank()) { mots.add(w); pagesMots.add(l.page()); }
            if (mots.isEmpty()) continue;
            for (int i = 0; i < mots.size(); i += pas) {
                int fin = Math.min(mots.size(), i + taille);
                // Un dernier passage trop court est rattaché au précédent
                if (i > 0 && fin - i < taille / 4) break;
                r.add(new Morceau(pagesMots.get(i), pagesMots.get(fin - 1), s.titre(), String.join(" ", mots.subList(i, fin)), s.bibliographie()));
                if (fin == mots.size()) break;
            }
        }
        return r;
    }
}

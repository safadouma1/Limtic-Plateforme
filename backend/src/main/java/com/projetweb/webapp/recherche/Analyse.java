package com.projetweb.webapp.recherche;

import org.apache.lucene.analysis.*;
import org.apache.lucene.analysis.en.EnglishPossessiveFilter;
import org.apache.lucene.analysis.en.PorterStemFilter;
import org.apache.lucene.analysis.fr.FrenchLightStemFilter;
import org.apache.lucene.analysis.miscellaneous.ASCIIFoldingFilter;
import org.apache.lucene.analysis.standard.StandardTokenizer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.util.ElisionFilter;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.*;

/**
 * Analyseurs de texte propres à chaque langue (§26.1) : minuscules, élisions (l', d'), suppression des accents,
 * mots vides, racinisation légère (français) ou Porter (anglais). Tout est local : aucune bibliothèque distante.
 */
public final class Analyse {
    private Analyse() {}

    public static final String FR = "fr";
    public static final String EN = "en";

    public static final Set<String> STOP_FR = Set.of(("a au aux avec ce ces cet cette dans de des du elle elles en et eux il ils je la le les leur leurs lui ma mais me meme mes moi mon ne nos notre nous on ou par pas pour qu que qui sa se ses son sur ta te tes toi ton tu un une vos votre vous c d j l m n s t y ete etre avoir ont est sont sera etait fait faire comme plus moins tres aussi ainsi alors donc car si sans sous entre vers chez dont lors cela ceci celle celui ceux celles autre autres tout tous toute toutes chaque plusieurs peu peut peuvent afin travers grace selon notamment egalement particulier dun dune nest cest permet permettant propose proposons proposee proposees approche methode resultats travail these memoire").split(" "));
    public static final Set<String> STOP_EN = Set.of(("a an and are as at be been being but by can could did do does for from had has have he her his how i if in into is it its may more most no not of on or our over such than that the their them then there these they this those through to under up was we were what when where which while who will with within without would also both each other some any using used use based new two three one paper study propose proposed approach method methods results show shows via however thus therefore well between among further first second").split(" "));
    private static final CharArraySet ELISIONS = new CharArraySet(List.of("l", "m", "t", "qu", "n", "s", "j", "d", "c", "jusqu", "quoiqu", "lorsqu", "puisqu"), true);

    private static final Analyzer ANALYSEUR_FR = analyseur(FR);
    private static final Analyzer ANALYSEUR_EN = analyseur(EN);

    public static Analyzer analyseur(String langue) {
        return new Analyzer() {
            @Override
            protected TokenStreamComponents createComponents(String champ) {
                Tokenizer source = new StandardTokenizer();
                TokenStream ts = new LowerCaseFilter(source);
                ts = FR.equals(langue) ? new ElisionFilter(ts, ELISIONS) : new EnglishPossessiveFilter(ts);
                ts = new ASCIIFoldingFilter(ts);
                CharArraySet stop = new CharArraySet(FR.equals(langue) ? STOP_FR : STOP_EN, true);
                ts = new StopFilter(ts, stop);
                ts = FR.equals(langue) ? new FrenchLightStemFilter(ts) : new PorterStemFilter(ts);
                return new TokenStreamComponents(source, ts);
            }
        };
    }

    public static Analyzer pour(String langue) { return FR.equals(langue) ? ANALYSEUR_FR : ANALYSEUR_EN; }

    /** Racines du texte dans la langue donnée. */
    public static List<String> racines(String texte, String langue) {
        List<String> r = new ArrayList<>();
        if (texte == null || texte.isBlank()) return r;
        try (TokenStream ts = pour(langue).tokenStream("t", new StringReader(texte))) {
            CharTermAttribute a = ts.addAttribute(CharTermAttribute.class);
            ts.reset();
            while (ts.incrementToken()) { String t = a.toString(); if (t.length() > 1 || Character.isDigit(t.charAt(0))) r.add(t); }
            ts.end();
        } catch (IOException e) { throw new UncheckedIOException(e); }
        return r;
    }

    /** Normalisation Unicode (ligatures, accents composés, espaces insécables, césures). */
    public static String normaliserUnicode(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC);
        return n.replace(' ', ' ').replace("­", "").replace('’', '\'').replace('‘', '\'')
                .replace('“', '"').replace('”', '"').replace('–', '-').replace('—', '-')
                .replaceAll("[\\p{Cntrl}&&[^\n\t]]", " ");
    }

    /** Forme comparable : minuscules, sans accents, ponctuation remplacée par des espaces. */
    public static String plat(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    public static List<String> mots(String s) {
        String p = plat(s);
        return p.isEmpty() ? List.of() : Arrays.asList(p.split(" "));
    }

    /** Détection de la langue (français / anglais) par la proportion de mots vides de chaque langue. */
    public static String langue(String texte) {
        int fr = 0, en = 0;
        for (String m : mots(texte.length() > 20000 ? texte.substring(0, 20000) : texte)) {
            if (STOP_FR.contains(m) && !STOP_EN.contains(m)) fr++;
            else if (STOP_EN.contains(m) && !STOP_FR.contains(m)) en++;
        }
        if (fr + en < 3) return null;
        return fr >= en ? FR : EN;
    }

    public static boolean motVide(String motPlat) { return STOP_FR.contains(motPlat) || STOP_EN.contains(motPlat); }

    /** Découpage en phrases (simple et robuste aux abréviations courantes). */
    public static List<String> phrases(String texte) {
        List<String> r = new ArrayList<>();
        if (texte == null) return r;
        for (String p : texte.replaceAll("\\s+", " ").split("(?<=[.!?])\\s+(?=[A-ZÉÈÀÂÎÔÛÇ0-9(\"«])")) {
            String t = p.trim();
            if (t.length() > 25) r.add(t);
        }
        return r;
    }

    public static String tronquer(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, Math.max(0, max - 1)).replaceAll("\\s+\\S*$", "") + "…";
    }

    /** Distance d'édition bornée (suggestions de reformulation). */
    public static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }
}

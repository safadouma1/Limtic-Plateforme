package com.projetweb.webapp.recherche;

import com.lowagie.text.*;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * Génère les PDF du corpus d'essai (§31.1) à partir des données du rapport 2025 : une notice par publication,
 * chapitre ou mémoire (titre, auteurs, résumé, mots-clés) et, pour chaque thèse, une page de garde,
 * le résumé et une table des matières. Ces PDF passent ensuite par le même pipeline qu'un dépôt réel.
 */
public final class CorpusDemo {
    private CorpusDemo() {}

    private static final Font TITRE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 17);
    private static final Font SOUS = FontFactory.getFont(FontFactory.HELVETICA_OBLIQUE, 11);
    private static final Font NORMAL = FontFactory.getFont(FontFactory.TIMES_ROMAN, 11);
    private static final Font PETIT = FontFactory.getFont(FontFactory.HELVETICA, 9);
    private static final Font SECTION = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12);

    /** Article, communication ou chapitre : une page au format d'une notice d'article. */
    public static byte[] notice(String titre, String auteurs, String venue, Integer annee, String resume, List<String> motsCles, boolean francais) {
        return pdf(titre, auteurs, "LIMTIC – fonds documentaire", doc -> {
            doc.add(para(titre, TITRE, 8));
            if (auteurs != null) doc.add(para(auteurs, SOUS, 4));
            doc.add(para("Laboratoire LIMTIC (LR16ES06), Institut Supérieur d'Informatique, Université de Tunis El Manar", PETIT, 2));
            if (venue != null || annee != null)
                doc.add(para((venue == null ? "" : venue) + (annee == null ? "" : (venue == null ? "" : ", ") + annee), PETIT, 14));
            doc.add(para(francais ? "Résumé" : "Abstract", SECTION, 4));
            doc.add(para(resume, NORMAL, 10));
            if (motsCles != null && !motsCles.isEmpty())
                doc.add(para((francais ? "Mots-clés : " : "Keywords: ") + String.join("; ", motsCles), NORMAL, 10));
        });
    }

    /** Thèse : page de garde, résumé, table des matières. */
    public static byte[] these(String titre, String encadrants, Integer annee, String resume) {
        return pdf(titre, encadrants, "Thèse de doctorat en informatique – Université de Tunis El Manar", doc -> {
            doc.add(para("Université de Tunis El Manar", SOUS, 2));
            doc.add(para("Institut Supérieur d'Informatique – Laboratoire LIMTIC (LR16ES06)", SOUS, 60));
            doc.add(para("THÈSE", TITRE, 6));
            doc.add(para("présentée en vue de l'obtention du diplôme de Doctorat en Informatique", NORMAL, 30));
            doc.add(para(titre, TITRE, 40));
            if (encadrants != null) doc.add(para("Sous la direction de : " + encadrants, NORMAL, 6));
            if (annee != null) doc.add(para("Soutenue en " + annee, NORMAL, 6));
            doc.newPage();
            doc.add(para("Résumé", SECTION, 6));
            doc.add(para(resume, NORMAL, 10));
            doc.newPage();
            doc.add(para("Table des matières", SECTION, 10));
            String[][] toc = {{"Introduction générale", "1"}, {"Chapitre 1 : État de l'art", "7"}, {"Chapitre 2 : Première contribution", "41"},
                    {"Chapitre 3 : Deuxième contribution", "73"}, {"Chapitre 4 : Expérimentations et résultats", "105"},
                    {"Conclusion générale et perspectives", "139"}, {"Bibliographie", "145"}};
            for (String[] t : toc) doc.add(para(t[0] + " " + ".".repeat(Math.max(4, 70 - t[0].length())) + " " + t[1], NORMAL, 4));
        });
    }

    /** Mémoire de mastère : page de garde et résumé. */
    public static byte[] memoire(String sujet, String encadrants, Integer annee, String resume, List<String> motsCles, boolean francais) {
        return pdf(sujet, encadrants, "Mémoire de mastère de recherche – ISI", doc -> {
            doc.add(para("Institut Supérieur d'Informatique – Université de Tunis El Manar", SOUS, 40));
            doc.add(para(francais ? "MÉMOIRE DE MASTÈRE DE RECHERCHE" : "RESEARCH MASTER THESIS", SECTION, 20));
            doc.add(para(sujet, TITRE, 30));
            if (encadrants != null) doc.add(para((francais ? "Encadrement : " : "Supervisor: ") + encadrants, NORMAL, 4));
            if (annee != null) doc.add(para((francais ? "Soutenu en " : "Defended in ") + annee, NORMAL, 4));
            doc.newPage();
            doc.add(para(francais ? "Résumé" : "Abstract", SECTION, 6));
            doc.add(para(resume, NORMAL, 10));
            if (motsCles != null && !motsCles.isEmpty())
                doc.add(para((francais ? "Mots-clés : " : "Keywords: ") + String.join("; ", motsCles), NORMAL, 6));
        });
    }

    private interface Contenu { void ecrire(Document d) throws DocumentException; }

    private static byte[] pdf(String titre, String auteur, String entete, Contenu c) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 60, 60, 70, 60);
        PdfWriter w = PdfWriter.getInstance(doc, out);
        w.setPageEvent(new PdfPageEventHelper() {
            @Override
            public void onEndPage(PdfWriter writer, Document document) {
                ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_CENTER, new Phrase(entete, PETIT),
                        (document.left() + document.right()) / 2, document.top() + 25, 0);
                ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_CENTER, new Phrase(String.valueOf(writer.getPageNumber()), PETIT),
                        (document.left() + document.right()) / 2, document.bottom() - 25, 0);
            }
        });
        doc.addTitle(titre);
        if (auteur != null) doc.addAuthor(auteur);
        doc.addSubject("Jeu d'essai du moteur de recherche LIMTIC (document de démonstration)");
        doc.open();
        try { c.ecrire(doc); } catch (DocumentException e) { throw new IllegalStateException(e); }
        doc.close();
        return out.toByteArray();
    }

    private static Paragraph para(String t, Font f, float apres) {
        Paragraph p = new Paragraph(t == null ? "" : t, f);
        p.setSpacingAfter(apres);
        p.setLeading(f.getSize() * 1.35f);
        return p;
    }
}

package com.projetweb.webapp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.*;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.projetweb.webapp.recherche.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Partie 3 : moteur de recherche documentaire local (dépôt, pipeline, index, recherche, confidentialité, qualité). */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:recherche;DB_CLOSE_DELAY=-1",
        "gemini.api-key=", "app.recherche.index-dir=memoire", "app.documents.dir=target/documents-test-RechercheTests",
        "app.rate-limit.per-minute=100000"
})
@AutoConfigureMockMvc
class RechercheTests {

    @Autowired MockMvc mvc;
    @Autowired DocumentService service;
    @Autowired DocumentRechercheRepository documents;
    final ObjectMapper json = new ObjectMapper();

    private String jeton(String email) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"admin123\"}")).andReturn().getResponse().getContentAsString();
        return "Bearer " + body.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
    }

    private JsonNode chercher(String q, String mode, String auth) throws Exception {
        var req = get("/api/public/recherche").param("q", q).param("taille", "20");
        if (mode != null) req = req.param("mode", mode);
        if (auth != null) req = req.header("Authorization", auth);
        return json.readTree(mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static List<String> titres(JsonNode r) {
        return StreamSupport.stream(r.get("resultats").spliterator(), false).map(x -> x.get("titre").asText()).toList();
    }

    @Test
    void corpusDEssaiTraiteEtPublie() {
        long publies = documents.findByStatut(DocumentRecherche.Statut.PUBLIE).size();
        assertTrue(publies >= 65, "corpus publié : " + publies);
        assertTrue(documents.findAll().stream().noneMatch(d -> d.getStatut() == DocumentRecherche.Statut.ECHEC));
    }

    @Test
    void rechercheTranslingueSurlignageEtExplication() throws Exception {
        // Requête française, documents anglais (Annexe H, n° 4)
        JsonNode r = chercher("tatouage vidéo", "lexicale", null);
        assertTrue(titres(r).subList(0, 3).stream().anyMatch(t -> t.toLowerCase().contains("watermarking")), titres(r).toString());
        JsonNode h = chercher("chiffrement léger d'images pour l'IoT", "hybride", null);
        assertTrue(titres(h).subList(0, 3).stream().anyMatch(t -> t.contains("Light-Crypt") || t.contains("Secure Image Transmission") || t.contains("Ascon")));
        JsonNode premier = h.get("resultats").get(0);
        assertTrue(StreamSupport.stream(premier.get("extrait").spliterator(), false).anyMatch(s -> s.get("m").asBoolean()), "extrait surligné");
        assertTrue(premier.get("pourquoi").get("contribution").get("methode").asText().contains("Reciprocal Rank Fusion"));
        assertTrue(premier.get("pageDebut").asInt() >= 1);
        // Facettes et durée
        assertTrue(h.get("facettes").get("type").size() > 0);
        assertTrue(h.get("dureeMs").asLong() < 2000);
    }

    @Test
    void absenceDeResultatProposeDesReformulations() throws Exception {
        JsonNode r = chercher("segmentaton glioms", "lexicale", null);
        JsonNode s = chercher("xqzwv", "lexicale", null);
        assertEquals(0, s.get("total").asInt());
        assertTrue(s.get("suggestions").get("essayerSemantique").asBoolean());
        assertTrue(r.get("total").asInt() > 0, "correction par le lexique et les racines");
    }

    @Test
    void confidentialiteAppliqueeDansLIndex() throws Exception {
        DocumentRecherche prive = documents.findByStatut(DocumentRecherche.Statut.PUBLIE).stream()
                .filter(d -> d.getVisibilite() == DocumentRecherche.Visibilite.PRIVE).findFirst().orElseThrow();
        DocumentRecherche interne = documents.findByStatut(DocumentRecherche.Statut.PUBLIE).stream()
                .filter(d -> d.getVisibilite() == DocumentRecherche.Visibilite.INTERNE).findFirst().orElseThrow();
        for (DocumentRecherche d : List.of(prive, interne)) {
            JsonNode anonyme = chercher(d.getTitre(), "hybride", null);
            assertFalse(titres(anonyme).contains(d.getTitre()), "fuite dans les résultats : " + d.getTitre());
            mvc.perform(get("/api/public/documents/" + d.getId())).andExpect(status().isNotFound());
            mvc.perform(get("/api/public/recherche/suggestions").param("prefixe", d.getTitre().substring(0, 12)))
                    .andExpect(content().string(not(containsString(d.getTitre()))));
            // Le total sans filtre ne compte que les documents visibles
            JsonNode tous = chercher("", null, null);
            assertTrue(StreamSupport.stream(tous.get("resultats").spliterator(), false).noneMatch(x -> x.get("id").asLong() == d.getId()));
        }
        String admin = jeton("admin@limtic.local"), chercheur = jeton("chercheur@limtic.local");
        assertTrue(titres(chercher(prive.getTitre(), "lexicale", admin)).contains(prive.getTitre()));
        assertTrue(titres(chercher(interne.getTitre(), "lexicale", chercheur)).contains(interne.getTitre()));
        assertFalse(titres(chercher(prive.getTitre(), "lexicale", chercheur)).contains(prive.getTitre()));
        // Comptes publics : moins de documents qu'un administrateur
        assertTrue(chercher("", null, null).get("total").asInt() < chercher("", null, admin).get("total").asInt());
    }

    @Test
    void embargoMasqueLeFichier() throws Exception {
        DocumentRecherche these = documents.findByStatut(DocumentRecherche.Statut.PUBLIE).stream()
                .filter(d -> d.getEmbargoJusquau() != null).findFirst().orElseThrow();
        mvc.perform(get("/api/public/documents/" + these.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.pdfDisponible").value(false)).andExpect(jsonPath("$.motifPdfIndisponible", containsString("embargo")))
                .andExpect(jsonPath("$.resume", not(emptyOrNullString())));
        mvc.perform(get("/api/public/documents/" + these.getId() + "/pdf")).andExpect(status().isForbidden());
        DocumentRecherche publicDoc = documents.findByStatut(DocumentRecherche.Statut.PUBLIE).stream()
                .filter(d -> d.visibiliteEffective() == DocumentRecherche.Visibilite.PUBLIC).findFirst().orElseThrow();
        mvc.perform(get("/api/public/documents/" + publicDoc.getId() + "/pdf")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"));
        mvc.perform(get("/api/public/documents/" + publicDoc.getId())).andExpect(jsonPath("$.similaires", hasSize(5)))
                .andExpect(jsonPath("$.bibtex", startsWith("@")));
    }

    @Test
    void depotTraitementVerificationPublicationRetrait() throws Exception {
        String admin = jeton("admin@limtic.local");
        byte[] pdf = article();
        String rep = mvc.perform(multipart("/api/documents").file(new MockMultipartFile("fichiers", "article.pdf", "application/pdf", pdf))
                        .header("Authorization", admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = json.readTree(rep).get("deposes").get(0).get("id").asLong();
        service.attendre();
        DocumentRecherche d = documents.findById(id).orElseThrow();
        assertEquals(DocumentRecherche.Statut.A_VERIFIER, d.getStatut(), d.getMessageErreur());
        assertEquals(DocumentRecherche.Visibilite.PRIVE, d.getVisibilite(), "privé par défaut");
        assertTrue(d.getTitre().startsWith("Quantum-inspired scheduling"), d.getTitre());
        assertEquals("en", d.getLangue());
        assertEquals(DocumentRecherche.OrigineResume.AUTEUR, d.getOrigineResume());
        assertTrue(d.getResume().startsWith("We study"), d.getResume());
        assertTrue(d.getMotsClesAuteur().contains("hydroponic greenhouses"), d.getMotsClesAuteur().toString());
        assertEquals("10.1234/limtic.2026.042", d.getDoi());
        assertEquals(3, d.getNbPages());
        assertFalse(d.getAxeIds().isEmpty(), "axe proposé");
        mvc.perform(get("/api/documents/" + id).header("Authorization", admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nbPassagesBibliographie", greaterThan(0)))
                .andExpect(jsonPath("$.journal[*].etape", hasItem("EXTRACTION")))
                // en-têtes et pieds de page répétés retirés du texte indexé
                .andExpect(jsonPath("$.apercuPassages[0].texte", not(containsString("Proceedings of the LIMTIC Workshop"))));
        // Non publié : introuvable
        assertFalse(titres(chercher("hydroponic greenhouse scheduling", "lexicale", null)).contains(d.getTitre()));
        // Publication publique sans attestation : refusée
        mvc.perform(put("/api/documents/" + id).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"titre\":\"" + d.getTitre() + "\",\"visibilite\":\"PUBLIC\"}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/documents/" + id).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"titre\":\"" + d.getTitre() + "\",\"visibilite\":\"PUBLIC\",\"attestationDroits\":true,\"motsCles\":[\"hydroponic greenhouses\"]}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/documents/" + id + "/publier").header("Authorization", admin)).andExpect(status().isOk());
        JsonNode r = chercher("ordonnancement irrigation hydroponic", "hybride", null);
        assertEquals(d.getTitre(), r.get("resultats").get(0).get("titre").asText());
        // Terme présent seulement dans le corps du texte (page 2), pas dans le titre ni le résumé
        JsonNode corps = chercher("nutrient pumps", "lexicale", null);
        assertEquals(id, corps.get("resultats").get(0).get("id").asLong());
        assertEquals(2, corps.get("resultats").get(0).get("pageDebut").asInt());
        // Doublon refusé
        String dbl = mvc.perform(multipart("/api/documents").file(new MockMultipartFile("fichiers", "copie.pdf", "application/pdf", pdf))
                .header("Authorization", admin)).andReturn().getResponse().getContentAsString();
        assertTrue(dbl.contains("identique"), dbl);
        // Retrait : disparaît immédiatement
        mvc.perform(post("/api/documents/" + id + "/retirer").header("Authorization", admin)).andExpect(status().isOk());
        assertFalse(titres(chercher("nutrient pumps", "lexicale", null)).contains(d.getTitre()));
        mvc.perform(get("/api/public/documents/" + id)).andExpect(status().isNotFound());
    }

    @Test
    void depotRefuseUnFormatNonAccepte() throws Exception {
        String admin = jeton("admin@limtic.local");
        String r = mvc.perform(multipart("/api/documents").file(new MockMultipartFile("fichiers", "faux.pdf", "application/pdf", "<html>script</html>".getBytes()))
                .header("Authorization", admin)).andReturn().getResponse().getContentAsString();
        assertTrue(r.contains("format non accepté"), r);
        mvc.perform(multipart("/api/documents").file(new MockMultipartFile("fichiers", "a.pdf", "application/pdf", article())))
                .andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/documents").file(new MockMultipartFile("fichiers", "a.pdf", "application/pdf", article()))
                .header("Authorization", jeton("user@limtic.local"))).andExpect(status().isForbidden());
    }

    @Test
    void qualiteDuMoteurSurLeJeuDEssai() throws Exception {
        String admin = jeton("admin@limtic.local");
        JsonNode r = json.readTree(mvc.perform(get("/api/admin/moteur/evaluation").header("Authorization", admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertTrue(r.get("modes").get(0).get("requetes").asInt() >= 30);
        for (JsonNode m : r.get("modes")) {
            assertTrue(m.get("ndcg10").asDouble() >= 0.6, m.get("mode") + " nDCG@10 = " + m.get("ndcg10"));
            assertTrue(m.get("mrr").asDouble() >= 0.6, m.get("mode") + " MRR = " + m.get("mrr"));
        }
    }

    @Test
    void thematiquesEtLexique() throws Exception {
        mvc.perform(get("/api/public/thematiques")).andExpect(status().isOk())
                .andExpect(jsonPath("$.axes", hasSize(4))).andExpect(jsonPath("$.themes[0].nombre", greaterThan(1)));
        mvc.perform(get("/api/public/recherche/suggestions").param("prefixe", "segm")).andExpect(jsonPath("$", not(empty())));
        mvc.perform(get("/api/admin/moteur/lexique")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/admin/moteur/parametres").header("Authorization", jeton("admin@limtic.local")).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isForbidden());   // réservé au super-administrateur
    }

    @Test
    void nettoyageDuTexte() {
        List<Extracteur.Page> pages = new ArrayList<>();
        String[] mots = {"alpha", "beta", "gamma", "delta"};
        for (int i = 1; i <= 4; i++)
            pages.add(new Extracteur.Page(i, "Revue X – vol. " + i + "\nIntroduction " + mots[i - 1] + " du chapitre\nLe réseau " + mots[i - 1]
                    + " de classi-\nfication fonctionne.\nSuite " + mots[i - 1] + " du texte\nFin " + mots[i - 1] + "\n" + i));
        String t = Extracteur.joindre(Extracteur.nettoyer(pages));
        assertFalse(t.contains("Revue X"), t);
        assertTrue(t.contains("classification"), t);
        assertEquals("fr", Analyse.langue("Les résultats de cette thèse montrent que la méthode est efficace pour les images."));
        assertEquals("en", Analyse.langue("The results of this thesis show that the method is efficient for images."));
    }

    /** Article de test en trois pages : en-tête répété, résumé de l'auteur, mots-clés, corps, bibliographie. */
    static byte[] article() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 60, 60, 70, 60);
        PdfWriter w = PdfWriter.getInstance(doc, out);
        Font petit = FontFactory.getFont(FontFactory.HELVETICA, 9);
        w.setPageEvent(new PdfPageEventHelper() {
            @Override public void onEndPage(PdfWriter writer, Document d) {
                ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_CENTER, new Phrase("Proceedings of the LIMTIC Workshop 2026", petit), 300, 800, 0);
                ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_CENTER, new Phrase(String.valueOf(writer.getPageNumber()), petit), 300, 30, 0);
            }
        });
        doc.open();
        Font normal = FontFactory.getFont(FontFactory.TIMES_ROMAN, 11), gras = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12);
        doc.add(new Paragraph("Quantum-inspired scheduling of irrigation in hydroponic greenhouses", FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18)));
        doc.add(new Paragraph("Walid Barhoumi, Haythem Ghazouani – DOI: 10.1234/limtic.2026.042", normal));
        doc.add(new Paragraph("Abstract", gras));
        doc.add(new Paragraph("We study the scheduling of irrigation tasks in hydroponic greenhouses with a quantum-inspired evolutionary algorithm. "
                + "The method reduces water consumption while keeping crop growth stable, as shown on a real greenhouse dataset collected in 2025.", normal));
        doc.add(new Paragraph("Keywords: hydroponic greenhouses; irrigation scheduling; evolutionary algorithm", normal));
        doc.add(new Paragraph("1. Introduction", gras));
        doc.add(new Paragraph("Precision agriculture requires efficient use of water. ".repeat(20), normal));
        doc.newPage();
        doc.add(new Paragraph("2. Method", gras));
        doc.add(new Paragraph("The controller activates the nutrient pumps only when the predicted moisture falls below a threshold. ".repeat(6), normal));
        doc.newPage();
        doc.add(new Paragraph("References", gras));
        doc.add(new Paragraph("[1] Smith J. Greenhouse control. Journal of Agricultural Engineering, 2020.", normal));
        doc.close();
        return out.toByteArray();
    }
}

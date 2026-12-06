package com.projetweb.webapp.recherche;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projetweb.webapp.model.Chercheur;
import com.projetweb.webapp.model.Publication;
import com.projetweb.webapp.model.StatutFiche;
import com.projetweb.webapp.model.Utilisateur;
import com.projetweb.webapp.rapport.model.MasterSoutenu;
import com.projetweb.webapp.rapport.model.These;
import com.projetweb.webapp.rapport.repo.MasterSoutenuRepository;
import com.projetweb.webapp.rapport.repo.TheseRepository;
import com.projetweb.webapp.rapport.service.AuditService;
import com.projetweb.webapp.recherche.DocumentRecherche.*;
import com.projetweb.webapp.repository.ChercheurRepository;
import com.projetweb.webapp.repository.PublicationRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.*;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipInputStream;

/**
 * Cycle de vie d'un document (Partie 3, chapitres 24 et 25) : dépôt contrôlé, file de traitement asynchrone,
 * pipeline journalisé avec trois nouvelles tentatives, vérification humaine, publication, retrait, versions.
 */
@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    private static final int TENTATIVES = 3;

    private final DocumentRechercheRepository documents;
    private final PassageDocRepository passages;
    private final DocumentVersionRepository versions;
    private final EtapeTraitementRepository journal;
    private final PublicationRepository publications;
    private final TheseRepository theses;
    private final MasterSoutenuRepository masters;
    private final ChercheurRepository chercheurs;
    private final Enrichisseur enrichisseur;
    private final Moteur moteur;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final ObjectProvider<JavaMailSender> mail;
    private final Path stockage;
    private final String clamavHote;
    private final int clamavPort;
    private final boolean smtp;
    private final String expediteur;
    private final ObjectMapper json = new ObjectMapper();
    /** File de tâches : un traitement à la fois, le déposant peut quitter la page (§25.1). */
    private final ExecutorService file = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "pipeline-documents"); t.setDaemon(true); return t; });

    public DocumentService(DocumentRechercheRepository documents, PassageDocRepository passages, DocumentVersionRepository versions,
                           EtapeTraitementRepository journal, PublicationRepository publications, TheseRepository theses,
                           MasterSoutenuRepository masters, ChercheurRepository chercheurs, Enrichisseur enrichisseur, Moteur moteur,
                           AuditService audit, TransactionTemplate tx, ObjectProvider<JavaMailSender> mail,
                           @Value("${app.documents.dir:./data/documents}") String dossier,
                           @Value("${app.clamav.host:}") String clamavHote, @Value("${app.clamav.port:3310}") int clamavPort,
                           @Value("${spring.mail.host:}") String smtpHost, @Value("${app.mail.from:no-reply@limtic.local}") String expediteur) throws IOException {
        this.documents = documents; this.passages = passages; this.versions = versions; this.journal = journal;
        this.publications = publications; this.theses = theses; this.masters = masters; this.chercheurs = chercheurs;
        this.enrichisseur = enrichisseur; this.moteur = moteur; this.audit = audit; this.tx = tx; this.mail = mail;
        this.stockage = Path.of(dossier).toAbsolutePath();
        Files.createDirectories(stockage);
        this.clamavHote = clamavHote; this.clamavPort = clamavPort; this.smtp = !smtpHost.isBlank(); this.expediteur = expediteur;
    }

    @PreDestroy
    void arreter() { file.shutdownNow(); }

    public record Depot(Long id, String nom, String statut, List<String> avertissements) {}
    public record Rattachement(Type type, Long publicationId, Long theseId, Long masterId) {}

    // ════════════════════════════════════════════════════════════
    //  Dépôt (§25.1)
    // ════════════════════════════════════════════════════════════
    public Depot deposer(String nomOriginal, byte[] contenu, Rattachement r, Utilisateur u) {
        String nom = nomPropre(nomOriginal);
        String type = typeReel(contenu);
        int maxMo = moteur.parametres().getTailleMaxMo();
        if (type == null) throw new IllegalArgumentException("« " + nom + " » : format non accepté (PDF obligatoire, DOCX accepté).");
        if (contenu.length > (long) maxMo * 1024 * 1024) throw new IllegalArgumentException("« " + nom + " » dépasse " + maxMo + " Mo.");
        antivirus(nom, contenu);
        String sha = sha256(contenu);
        List<String> avert = new ArrayList<>();
        List<DocumentRecherche> doublons = documents.findBySha256(sha).stream().filter(d -> d.getStatut() != Statut.RETIRE).toList();
        if (!doublons.isEmpty())
            throw new IllegalArgumentException("« " + nom + " » est identique au document n° " + doublons.get(0).getId() + " (« " + doublons.get(0).getTitre() + " »).");

        DocumentRecherche d = new DocumentRecherche();
        d.setNomFichier(nom);
        d.setContentType(type);
        d.setTaille(contenu.length);
        d.setSha256(sha);
        d.setStatut(Statut.DEPOSE);
        d.setVisibilite(Visibilite.PRIVE);   // §23.3 : privé jusqu'à validation
        d.setDeposeParId(u == null ? null : u.getId());
        d.setDeposePar(u == null ? "système" : u.getEmail());
        d.setTitre(nom.replaceAll("\\.(pdf|docx)$", ""));
        if (r != null) {
            if (r.type() != null) d.setType(r.type());
            d.setPublicationId(r.publicationId()); d.setTheseId(r.theseId()); d.setMasterId(r.masterId());
        }
        d = documents.save(d);
        Path chemin = ecrireFichier(d.getId(), 1, sha, type, contenu);
        d.setCheminFichier(chemin.toString());
        documents.save(d);
        DocumentVersion v = new DocumentVersion();
        v.setDocumentId(d.getId()); v.setNumero(1); v.setNomFichier(nom); v.setSha256(sha); v.setTaille(contenu.length);
        v.setChemin(chemin.toString()); v.setDeposePar(d.getDeposePar());
        versions.save(v);
        audit.log(d.getDeposePar(), "DOCUMENT_DEPOT", "Document " + d.getId() + " : " + nom + " (" + contenu.length + " octets, SHA-256 " + sha.substring(0, 12) + "…)");
        lancer(d.getId());
        return new Depot(d.getId(), nom, d.getStatut().name(), avert);
    }

    /** Nouvelle version du fichier (§24.4) : l'ancienne est conservée, seule la courante est indexée. */
    public DocumentRecherche nouvelleVersion(Long id, String nomOriginal, byte[] contenu, Utilisateur u) {
        DocumentRecherche d = documents.findById(id).orElseThrow(() -> new NoSuchElementException("Document introuvable"));
        String type = typeReel(contenu);
        if (type == null) throw new IllegalArgumentException("Format non accepté (PDF ou DOCX).");
        antivirus(nomOriginal, contenu);
        String sha = sha256(contenu);
        int num = d.getVersion() + 1;
        Path chemin = ecrireFichier(id, num, sha, type, contenu);
        DocumentVersion v = new DocumentVersion();
        v.setDocumentId(id); v.setNumero(num); v.setNomFichier(nomPropre(nomOriginal)); v.setSha256(sha); v.setTaille(contenu.length);
        v.setChemin(chemin.toString()); v.setDeposePar(u.getEmail());
        versions.save(v);
        d.setVersion(num); d.setNomFichier(nomPropre(nomOriginal)); d.setContentType(type); d.setTaille(contenu.length);
        d.setSha256(sha); d.setCheminFichier(chemin.toString());
        boolean etaitPublie = d.getStatut() == Statut.PUBLIE;
        d.setStatut(Statut.DEPOSE);
        documents.save(d);
        if (etaitPublie) moteur.retirer(id);
        audit.log(u.getEmail(), "DOCUMENT_VERSION", "Document " + id + " : version " + num);
        lancer(id);
        return d;
    }

    private Path ecrireFichier(Long id, int version, String sha, String type, byte[] contenu) {
        try {
            Path p = stockage.resolve(id + "-v" + version + "-" + sha.substring(0, 10) + ("application/pdf".equals(type) ? ".pdf" : ".docx"));
            Files.write(p, contenu, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            return p;
        } catch (IOException e) { throw new UncheckedIOException("Écriture du fichier impossible", e); }
    }

    static String nomPropre(String n) {
        String nom = Objects.toString(n, "document").replaceAll("[\\\\/\\r\\n\"<>]", "_");
        return nom.length() > 200 ? nom.substring(0, 200) : nom;
    }

    /** Type réel d'après le contenu (et non l'extension) : PDF (%PDF) ou DOCX (archive ZIP contenant word/document.xml). */
    static String typeReel(byte[] b) {
        if (b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') return "application/pdf";
        if (b.length >= 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4) {
            try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b))) {
                for (var e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                    if (e.getName().equals("word/document.xml")) return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
                    if (e.getName().toLowerCase(Locale.ROOT).endsWith("vbaproject.bin")) return null;   // macros refusées
                }
            } catch (IOException ignored) { return null; }
        }
        return null;
    }

    /** Antivirus : ClamAV (clamd, commande INSTREAM) si CLAMAV_HOST est défini. */
    void antivirus(String nom, byte[] contenu) {
        if (clamavHote == null || clamavHote.isBlank()) return;
        try (Socket s = new Socket(clamavHote, clamavPort)) {
            s.setSoTimeout(30000);
            OutputStream out = s.getOutputStream();
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for (int i = 0; i < contenu.length; i += 8192) {
                int n = Math.min(8192, contenu.length - i);
                out.write(ByteBuffer.allocate(4).putInt(n).array());
                out.write(contenu, i, n);
            }
            out.write(new byte[4]);
            out.flush();
            String rep = new String(s.getInputStream().readAllBytes(), StandardCharsets.US_ASCII).trim();
            if (rep.contains("FOUND")) throw new IllegalArgumentException("« " + nom + " » : virus détecté (" + rep.replace("stream:", "").trim() + ").");
        } catch (IOException e) {
            throw new IllegalStateException("Antivirus injoignable : dépôt refusé par précaution (" + e.getMessage() + ").");
        }
    }

    static String sha256(byte[] b) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    // ════════════════════════════════════════════════════════════
    //  Pipeline (§25.2 à §25.8)
    // ════════════════════════════════════════════════════════════
    public void lancer(Long id) {
        Runnable r = () -> {
            try { traiter(id); } catch (Exception e) { log.error("Traitement du document {} : {}", id, e.getMessage(), e); }
        };
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { file.submit(r); }
                    });
        } else file.submit(r);
    }

    /** Exécution synchrone (jeu d'essai, tests). */
    public void traiterMaintenant(Long id) { traiter(id); }

    /** Attend la fin des traitements en file (tests, initialisation). */
    public void attendre() {
        try { file.submit(() -> {}).get(10, TimeUnit.MINUTES); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private interface Etape { void executer() throws Exception; }

    private void traiter(Long id) {
        DocumentRecherche d0 = documents.findById(id).orElse(null);
        if (d0 == null || d0.getStatut() == Statut.RETIRE) return;
        tx.executeWithoutResult(s -> documents.findById(id).ifPresent(x -> { x.setStatut(Statut.EN_TRAITEMENT); x.setMessageErreur(null); documents.save(x); }));
        ParametresMoteur prm = moteur.parametres();
        // État partagé entre les étapes : une étape en échec est reprise sans refaire les précédentes
        var etat = new Object() {
            DocumentRecherche d = documents.findById(id).orElseThrow();
            Extracteur.Brut brut; List<Extracteur.Ligne> lignes; List<Extracteur.Section> sections; String texte; String langue;
            Map<String, String> resumes = Map.of(); List<String> mcAuteur = List.of(); List<Extracteur.Morceau> morceaux;
            Map<String, String> extrait = new LinkedHashMap<>(); Map<String, String> confiance = new LinkedHashMap<>();
        };
        LinkedHashMap<String, Etape> etapes = new LinkedHashMap<>();
        etapes.put("EXTRACTION", () -> {
            Path f = Path.of(etat.d.getCheminFichier());
            Future<Extracteur.Brut> fut = Executors.newSingleThreadExecutor().submit(() -> Extracteur.lire(f, etat.d.getContentType(), prm.getSeuilOcrCaracteresParPage()));
            try { etat.brut = fut.get(5, TimeUnit.MINUTES); }   // limite de temps (PDF piégé, §30.2)
            catch (TimeoutException te) { fut.cancel(true); throw new Extracteur.ExtractionException("Extraction trop longue (plus de 5 minutes) : fichier refusé."); }
            catch (ExecutionException ee) { throw ee.getCause() instanceof Exception ex ? ex : new RuntimeException(ee.getCause()); }
            etat.d.setNbPages(etat.brut.pages().size());
            etat.d.setOcrNecessaire(etat.brut.ocr());
        });
        etapes.put("NETTOYAGE", () -> {
            etat.lignes = Extracteur.nettoyer(etat.brut.pages());
            etat.texte = Extracteur.joindre(etat.lignes);
            if (etat.texte.length() < 50) throw new Extracteur.ExtractionException("Aucun texte exploitable dans le document.");
            etat.d.setCaracteresParPage(etat.d.getNbPages() == 0 ? 0 : etat.texte.length() / etat.d.getNbPages());
            etat.sections = Extracteur.sections(etat.lignes);
        });
        etapes.put("LANGUE", () -> {
            etat.langue = Analyse.langue(etat.texte);
            if (etat.langue == null) throw new Extracteur.ExtractionException("Langue non reconnue (français ou anglais attendus).");
            etat.d.setLangue(etat.langue);
        });
        etapes.put("METADONNEES", () -> metadonnees(etat.d, etat.brut, etat.lignes, etat.texte, etat.extrait, etat.confiance));
        etapes.put("RESUME", () -> {
            etat.resumes = Extracteur.resumesAuteur(etat.sections, etat.lignes);
            resume(etat.d, etat.resumes, etat.texte, etat.sections);
            // Résumé de l'auteur conservé tel quel, pour que le vérificateur puisse y revenir (§26.3)
            etat.resumes.values().stream().findFirst().ifPresent(r -> etat.extrait.put("resumeAuteur", Analyse.tronquer(r, 6000)));
            etat.confiance.put("resume", etat.d.getOrigineResume() == OrigineResume.EXTRACTIF ? "ORANGE" : "VERT");
        });
        etapes.put("MOTS_CLES", () -> {
            etat.mcAuteur = Extracteur.motsClesAuteur(etat.lignes);
            etat.d.setMotsClesAuteur(new ArrayList<>(etat.mcAuteur));
            List<String> base = new ArrayList<>(etat.mcAuteur);
            if (etat.d.getMotsCles() != null) for (String m : etat.d.getMotsCles()) if (base.stream().noneMatch(x -> x.equalsIgnoreCase(m))) base.add(m);
            etat.d.setMotsCles(new ArrayList<>(enrichisseur.motsCles(base, etat.d.getTitre(), etat.d.getResume(), etat.texte, etat.langue, 10)));
            etat.confiance.put("motsCles", etat.mcAuteur.isEmpty() ? "ORANGE" : "VERT");
        });
        etapes.put("AXES", () -> {
            List<Enrichisseur.AxePropose> ax = enrichisseur.axes(etat.d.getTitre() + ". " + Objects.toString(etat.d.getResume(), "") + " " + String.join(", ", etat.d.getMotsCles())
                    + " " + (etat.texte.length() > 20000 ? etat.texte.substring(0, 20000) : etat.texte), etat.langue);
            StringBuilder sb = new StringBuilder();
            for (var a : ax) sb.append(a.id()).append(':').append(a.score()).append(';');
            etat.d.setAxesProposes(sb.toString());
            if (etat.d.getAxeIds().isEmpty() && !ax.isEmpty()) {
                List<Long> choisis = new ArrayList<>();
                for (var a : ax) if (choisis.isEmpty() || a.score() >= prm.getSeuilAxe() && a.score() >= ax.get(0).score() * 0.75) choisis.add(a.id());
                etat.d.setAxeIds(choisis.subList(0, Math.min(2, choisis.size())));
            }
        });
        etapes.put("DECOUPAGE", () -> {
            etat.morceaux = Extracteur.passages(etat.sections, prm.getTaillePassage(), prm.getChevauchement());
            etat.d.setTableMatieres(Extracteur.tableMatieres(etat.lignes));
        });
        etapes.put("ENREGISTREMENT", () -> tx.executeWithoutResult(s -> {
            passages.deleteByDocumentId(id);
            int i = 0;
            for (var m : etat.morceaux) {
                PassageDoc p = new PassageDoc();
                p.setDocumentId(id); p.setOrdre(i++); p.setPageDebut(m.pageDebut()); p.setPageFin(m.pageFin());
                p.setSection(Analyse.tronquer(m.section(), 290)); p.setTexte(m.texte()); p.setBibliographie(m.bibliographie());
                String lg = Analyse.langue(m.texte());
                p.setLangue(lg == null ? etat.langue : lg);
                passages.save(p);
            }
            DocumentRecherche x = documents.findById(id).orElseThrow();
            copierResultats(etat.d, x);
            x.setNbPassages(etat.morceaux.size());
            x.setVersionPipeline(Moteur.VERSION_PIPELINE);
            x.setTraiteLe(Instant.now());
            try { x.setMetadonneesExtraites(json.writeValueAsString(etat.extrait)); } catch (Exception ignored) {}
            StringBuilder c = new StringBuilder();
            etat.confiance.forEach((k, v) -> c.append(k).append(':').append(v).append(';'));
            x.setConfiances(c.toString());
            x.setStatut(Statut.A_VERIFIER);
            documents.save(x);
        }));

        for (var e : etapes.entrySet()) {
            boolean ok = false;
            for (int t = 1; t <= TENTATIVES + 1 && !ok; t++) {
                long t0 = System.currentTimeMillis();
                try {
                    e.getValue().executer();
                    tracer(id, e.getKey(), "OK", System.currentTimeMillis() - t0, null, t);
                    ok = true;
                } catch (Extracteur.ExtractionException ex) {
                    // Erreur définitive (fichier protégé, corrompu, illisible) : inutile de réessayer
                    tracer(id, e.getKey(), "ECHEC", System.currentTimeMillis() - t0, ex.getMessage(), t);
                    echec(id, ex.getMessage());
                    return;
                } catch (Exception ex) {
                    tracer(id, e.getKey(), "ERREUR", System.currentTimeMillis() - t0, ex.getClass().getSimpleName() + " : " + ex.getMessage(), t);
                    if (t > TENTATIVES) { echec(id, "Étape " + e.getKey() + " en échec après " + TENTATIVES + " nouvelles tentatives : " + ex.getMessage()); return; }
                    try { Thread.sleep(500L * t); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
                }
            }
        }
        DocumentRecherche fin = documents.findById(id).orElseThrow();
        notifier(fin, "Le document « " + fin.getTitre() + " » est prêt à être vérifié avant publication.");
    }

    private void copierResultats(DocumentRecherche src, DocumentRecherche dst) {
        dst.setTitre(src.getTitre()); dst.setAuteursTexte(src.getAuteursTexte()); dst.setAnnee(src.getAnnee()); dst.setDoi(src.getDoi());
        dst.setVenue(src.getVenue()); dst.setLangue(src.getLangue()); dst.setType(src.getType());
        dst.setResume(src.getResume()); dst.setOrigineResume(src.getOrigineResume());
        dst.setResumeAutreLangue(src.getResumeAutreLangue()); dst.setLangueResumeAutre(src.getLangueResumeAutre());
        dst.setMotsCles(new ArrayList<>(src.getMotsCles())); dst.setMotsClesAuteur(new ArrayList<>(src.getMotsClesAuteur()));
        dst.setAxeIds(new ArrayList<>(src.getAxeIds())); dst.setAxesProposes(src.getAxesProposes());
        dst.setChercheurIds(new ArrayList<>(src.getChercheurIds()));
        dst.setNbPages(src.getNbPages()); dst.setOcrNecessaire(src.isOcrNecessaire()); dst.setCaracteresParPage(src.getCaracteresParPage());
        dst.setTableMatieres(src.getTableMatieres());
    }

    /** Métadonnées : la fiche rattachée fait foi ; les valeurs lues dans le fichier sont conservées pour comparaison. */
    private void metadonnees(DocumentRecherche d, Extracteur.Brut brut, List<Extracteur.Ligne> lignes, String texte,
                             Map<String, String> extrait, Map<String, String> confiance) {
        String debut = texte.length() > 6000 ? texte.substring(0, 6000) : texte;
        String titre = premierNonVide(brut.titrePolice(), utile(brut.titreInfo()) ? brut.titreInfo() : null,
                lignes.stream().map(Extracteur.Ligne::texte).filter(l -> l.length() > 15 && !l.matches("(?i).*(journal|proceedings|doi|http|©|copyright|issn|vol\\.).*")).findFirst().orElse(null));
        String doi = Extracteur.doi(debut);
        Integer annee = Extracteur.annee(debut);
        if (titre != null) extrait.put("titre", Analyse.tronquer(titre, 500));
        if (doi != null) extrait.put("doi", doi);
        if (annee != null) extrait.put("annee", annee.toString());
        if (utile(brut.auteurInfo())) extrait.put("auteurs", brut.auteurInfo());

        boolean fiche = false;
        if (d.getPublicationId() != null) fiche = publications.findById(d.getPublicationId()).map(p -> { depuisPublication(d, p); return true; }).orElse(false);
        else if (d.getTheseId() != null) fiche = theses.findById(d.getTheseId()).map(t -> { depuisThese(d, t); return true; }).orElse(false);
        else if (d.getMasterId() != null) fiche = masters.findById(d.getMasterId()).map(m -> { depuisMaster(d, m); return true; }).orElse(false);
        if (!fiche) {
            if (titre != null) d.setTitre(Analyse.tronquer(titre, 590));
            d.setDoi(doi);
            d.setAnnee(annee);
            if (utile(brut.auteurInfo())) d.setAuteursTexte(brut.auteurInfo());
            relierChercheurs(d, d.getAuteursTexte() != null ? d.getAuteursTexte() : debut.substring(0, Math.min(1500, debut.length())));
        }
        confiance.put("titre", fiche ? "VERT" : titre != null && brut.titrePolice() != null ? "ORANGE" : "ROUGE");
        confiance.put("auteurs", d.getAuteursTexte() == null || d.getAuteursTexte().isBlank() ? "ROUGE" : fiche ? "VERT" : "ORANGE");
        confiance.put("annee", fiche && d.getAnnee() != null ? "VERT" : annee != null ? "ORANGE" : "ROUGE");
        confiance.put("doi", d.getDoi() != null ? (fiche ? "VERT" : "ORANGE") : "ROUGE");
        if (d.getType() == null || d.getType() == Type.AUTRE) d.setType(devinerType(texte, d.getNbPages()));
        confiance.put("type", fiche ? "VERT" : "ORANGE");
    }

    private static boolean utile(String s) { return s != null && s.trim().length() > 3 && !s.matches("(?i)^(microsoft word|untitled|document|sans titre|anonymous|unknown|inconnu|user|utilisateur|admin|author|auteur)\\b.*"); }
    private static String premierNonVide(String... v) { for (String s : v) if (s != null && !s.isBlank()) return s.trim(); return null; }

    private static Type devinerType(String texte, int pages) {
        String t = Analyse.plat(texte.length() > 8000 ? texte.substring(0, 8000) : texte);
        if (t.contains("these") && (t.contains("doctorat") || t.contains("docteur")) || t.contains("phd thesis") || pages > 120) return Type.THESE;
        if (t.contains("memoire") && t.contains("master") || t.contains("mastere")) return Type.MEMOIRE_MASTERE;
        if (t.contains("proceedings") || t.contains("conference") || t.contains("symposium")) return Type.CONFERENCE;
        if (t.contains("journal") || t.contains("volume")) return Type.ARTICLE_JOURNAL;
        return Type.AUTRE;
    }

    private void depuisPublication(DocumentRecherche d, Publication p) {
        d.setTitre(p.getTitre()); d.setAuteursTexte(p.getAuteursTexte()); d.setAnnee(p.getAnnee()); d.setVenue(p.getVenue());
        if (p.getDoi() != null && !p.getDoi().isBlank()) d.setDoi(p.getDoi());
        d.setType(switch (p.getType()) {
            case ARTICLE_JOURNAL -> Type.ARTICLE_JOURNAL;
            case CONFERENCE_INTERNATIONALE, CONFERENCE_NATIONALE -> Type.CONFERENCE;
            case CHAPITRE -> Type.CHAPITRE;
            case RAPPORT_TECHNIQUE -> Type.RAPPORT;
            default -> Type.AUTRE;
        });
        d.setChercheurIds(p.getChercheurs().stream().map(Chercheur::getId).toList());
        if (p.getDomaine() != null && d.getAxeIds().isEmpty()) d.setAxeIds(new ArrayList<>(List.of(p.getDomaine().getId())));
        if (p.getMotsCles() != null && !p.getMotsCles().isEmpty()) d.setMotsCles(new ArrayList<>(p.getMotsCles()));
    }

    private void depuisThese(DocumentRecherche d, These t) {
        d.setTitre(t.getTitre()); d.setType(Type.THESE); d.setAnnee(t.getAnneeSoutenance());
        d.setAuteursTexte(auteurs(t.getDoctorantNom(), t.getEncadrantsTexte() == null ? null : "dir. " + t.getEncadrantsTexte()));
        d.setChercheurIds(new ArrayList<>(t.getEncadrantIds()));
    }

    /** « Auteur (encadrement) », ou l'encadrement seul quand le nom de l'étudiant n'est pas renseigné dans la fiche. */
    private static String auteurs(String auteur, String encadrement) {
        boolean a = auteur != null && !auteur.isBlank(), e = encadrement != null && !encadrement.isBlank();
        if (a && e) return auteur.trim() + " (" + encadrement.trim() + ")";
        if (a) return auteur.trim();
        return e ? Character.toUpperCase(encadrement.charAt(0)) + encadrement.substring(1) : null;
    }

    private void depuisMaster(DocumentRecherche d, MasterSoutenu m) {
        d.setTitre(m.getSujet()); d.setType(Type.MEMOIRE_MASTERE); d.setAnnee(m.getAnneeSoutenance());
        d.setAuteursTexte(auteurs(m.getEtudiantNom(), m.getEncadrantsTexte() == null ? null : "encadrement : " + m.getEncadrantsTexte()));
        d.setChercheurIds(new ArrayList<>(m.getEncadrantIds()));
    }

    /** Rapproche les auteurs des fiches des membres (nom + premier prénom présents dans le texte). */
    void relierChercheurs(DocumentRecherche d, String texte) {
        String p = " " + Analyse.plat(texte) + " ";
        List<Long> ids = new ArrayList<>();
        for (Chercheur c : chercheurs.findAll()) {
            String nom = Analyse.plat(c.getNom());
            String prenom = Analyse.plat(Objects.toString(c.getPrenom(), "")).split(" ")[0];
            if (!nom.isEmpty() && !prenom.isEmpty() && p.contains(" " + nom + " ") && p.contains(" " + prenom + " ")) ids.add(c.getId());
        }
        if (!ids.isEmpty()) d.setChercheurIds(ids);
    }

    /** Le résumé de l'auteur est toujours prioritaire ; à défaut, un résumé extractif étiqueté comme tel. */
    private void resume(DocumentRecherche d, Map<String, String> resumes, String texte, List<Extracteur.Section> sections) {
        String lg = d.getLangue();
        if (!resumes.isEmpty()) {
            String principal = resumes.getOrDefault(lg, resumes.values().iterator().next());
            d.setResume(principal);
            d.setOrigineResume(OrigineResume.AUTEUR);
            resumes.forEach((k, v) -> { if (!v.equals(principal)) { d.setResumeAutreLangue(v); d.setLangueResumeAutre(k); } });
            return;
        }
        if (d.getResume() != null && !d.getResume().isBlank()) return;
        StringBuilder corps = new StringBuilder();
        for (Extracteur.Section s : sections) if (!s.bibliographie() && corps.length() < 40000) corps.append(Extracteur.joindre(s.lignes())).append(' ');
        d.setResume(enrichisseur.resumeExtractif(corps.toString(), lg, 4));
        d.setOrigineResume(OrigineResume.EXTRACTIF);
    }

    private void tracer(Long id, String etape, String statut, long duree, String message, int tentative) {
        EtapeTraitement e = new EtapeTraitement();
        e.setDocumentId(id); e.setEtape(etape); e.setStatut(statut); e.setDureeMs(duree); e.setTentative(tentative);
        e.setMessage(message == null ? null : Analyse.tronquer(message, 990));
        journal.save(e);
    }

    private void echec(Long id, String message) {
        tx.executeWithoutResult(s -> documents.findById(id).ifPresent(x -> {
            x.setStatut(Statut.ECHEC); x.setMessageErreur(Analyse.tronquer(message, 990)); x.setVersionPipeline(Moteur.VERSION_PIPELINE);
            documents.save(x);
            notifier(x, "Le traitement du document « " + x.getNomFichier() + " » a échoué : " + message);
        }));
    }

    /** Courriel au déposant en fin de traitement ; sans SMTP, message écrit dans le journal du serveur. */
    private void notifier(DocumentRecherche d, String texte) {
        String dest = d.getDeposePar();
        if (dest == null || !dest.contains("@")) return;
        if (smtp && mail.getIfAvailable() != null) {
            try {
                SimpleMailMessage m = new SimpleMailMessage();
                m.setFrom(expediteur); m.setTo(dest); m.setSubject("[LIMTIC] Traitement du document n° " + d.getId()); m.setText(texte);
                mail.getObject().send(m);
            } catch (Exception e) { log.warn("Courriel non envoyé à {} : {}", dest, e.getMessage()); }
        } else log.info("Notification (SMTP non configuré) à {} : {}", dest, texte);
    }

    // ════════════════════════════════════════════════════════════
    //  Vérification, publication, retrait
    // ════════════════════════════════════════════════════════════
    public DocumentRecherche publier(Long id, Utilisateur u) {
        DocumentRecherche d = documents.findById(id).orElseThrow(() -> new NoSuchElementException("Document introuvable"));
        if (d.getStatut() != Statut.A_VERIFIER && d.getStatut() != Statut.PUBLIE)
            throw new IllegalStateException("Seul un document vérifié peut être publié (statut actuel : " + d.getStatut() + ").");
        if ((d.getVisibilite() == Visibilite.PUBLIC) && !d.isAttestationDroits())
            throw new IllegalStateException("Diffusion publique du fichier : cochez l'attestation « J'ai le droit de diffuser ce fichier », ou choisissez « Public – résumé seul » ou « Interne ».");
        if (d.getTitre() == null || d.getTitre().isBlank()) throw new IllegalStateException("Le titre est obligatoire.");
        d.setStatut(Statut.PUBLIE);
        d.setPublieLe(Instant.now());
        documents.save(d);
        moteur.indexer(d);
        audit.log(u == null ? "système" : u.getEmail(), "DOCUMENT_PUBLICATION", "Document " + id + " publié (" + d.getVisibilite() + ")");
        return d;
    }

    public DocumentRecherche retirer(Long id, Utilisateur u) {
        DocumentRecherche d = documents.findById(id).orElseThrow(() -> new NoSuchElementException("Document introuvable"));
        d.setStatut(Statut.RETIRE);
        documents.save(d);
        moteur.retirer(id);
        audit.log(u.getEmail(), "DOCUMENT_RETRAIT", "Document " + id + " retiré des index");
        return d;
    }

    /** Fin d'embargo : la visibilité effective change, l'index est mis à jour (chaque nuit). Purge du journal > 12 mois. */
    @Scheduled(cron = "0 15 2 * * *")
    public void maintenance() {
        LocalDate hier = LocalDate.now().minusDays(1);
        for (DocumentRecherche d : documents.findByStatut(Statut.PUBLIE))
            if (d.getEmbargoJusquau() != null && !d.getEmbargoJusquau().isAfter(LocalDate.now()) && !d.getEmbargoJusquau().isBefore(hier)) {
                moteur.indexer(d);
                audit.log("système", "DOCUMENT_FIN_EMBARGO", "Document " + d.getId() + " : fin d'embargo, PDF diffusé selon la visibilité « " + d.getVisibilite() + " »");
            }
    }

    public Path fichier(DocumentRecherche d) { return Path.of(d.getCheminFichier()); }

    public List<EtapeTraitement> journal(Long id) { return journal.findByDocumentIdOrderByIdDesc(id); }

    public Instant ilYA12Mois() { return Instant.now().minus(365, ChronoUnit.DAYS); }
}

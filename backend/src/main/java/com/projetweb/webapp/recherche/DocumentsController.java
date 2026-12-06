package com.projetweb.webapp.recherche;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projetweb.webapp.model.Utilisateur;
import com.projetweb.webapp.rapport.service.Acces;
import com.projetweb.webapp.rapport.service.AuditService;
import com.projetweb.webapp.recherche.DocumentRecherche.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Back-office, module « Documents » (§27.3) : liste filtrable, dépôt par lot, écran de vérification,
 * publication, retrait, nouvelle version, relance du traitement, actions en lot, export.
 * Administrateur : tous les documents. Chercheur : ses propres dépôts.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentsController {

    public record Ligne(Long id, String titre, String auteurs, Integer annee, String type, String statut, String visibilite,
                        String langue, int nbPages, int nbPassages, String deposePar, Instant deposeLe, String messageErreur,
                        boolean resumeValide, int nbMotsCles, int nbAxes, int version) {}
    public record AxeScore(Long id, double score) {}
    public record Detail(DocumentRecherche document, List<AxeScore> axesProposes, Map<String, String> confiances,
                         Map<String, Object> extrait, Map<String, Object> fiche, List<DocumentVersion> versions,
                         List<EtapeTraitement> journal, List<PassageDoc> apercuPassages, long nbPassagesBibliographie) {}
    public record Modification(String titre, String auteursTexte, Integer annee, String doi, String venue, Type type, String langue,
                               String resume, String resumeAutreLangue, String langueResumeAutre, List<String> motsCles,
                               List<Long> axeIds, List<Long> chercheurIds, Visibilite visibilite, LocalDate embargoJusquau,
                               Boolean attestationDroits, Long publicationId, Long theseId, Long masterId) {}
    public record Lot(List<Long> ids, String action, Visibilite visibilite) {}
    public record ResultatLot(int traites, List<String> erreurs) {}

    private final DocumentRechercheRepository documents;
    private final PassageDocRepository passages;
    private final DocumentVersionRepository versions;
    private final DocumentService service;
    private final Enrichisseur enrichisseur;
    private final Moteur moteur;
    private final Acces acces;
    private final AuditService audit;
    private final com.projetweb.webapp.repository.PublicationRepository publications;
    private final com.projetweb.webapp.rapport.repo.TheseRepository theses;
    private final ObjectMapper json = new ObjectMapper();

    public DocumentsController(DocumentRechercheRepository documents, PassageDocRepository passages, DocumentVersionRepository versions,
                               DocumentService service, Enrichisseur enrichisseur, Moteur moteur, Acces acces, AuditService audit,
                               com.projetweb.webapp.repository.PublicationRepository publications,
                               com.projetweb.webapp.rapport.repo.TheseRepository theses) {
        this.documents = documents; this.passages = passages; this.versions = versions; this.service = service;
        this.enrichisseur = enrichisseur; this.moteur = moteur; this.acces = acces; this.audit = audit;
        this.publications = publications; this.theses = theses;
    }

    private Utilisateur deposant() {
        Utilisateur u = acces.courant();
        if (!Acces.admin(u) && !Acces.chercheur(u)) Acces.refuser("Le module Documents est réservé aux administrateurs et aux chercheurs.");
        return u;
    }

    private DocumentRecherche autorise(Long id, Utilisateur u) {
        DocumentRecherche d = documents.findById(id).orElseThrow(() -> new NoSuchElementException("Document introuvable"));
        if (!Acces.admin(u) && !Objects.equals(d.getDeposeParId(), u.getId())) Acces.refuser("Vous ne pouvez gérer que vos propres documents.");
        return d;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<Ligne> lister(@RequestParam(required = false) Statut statut, @RequestParam(required = false) Type type,
                              @RequestParam(required = false) Integer annee, @RequestParam(required = false) String q) {
        Utilisateur u = deposant();
        String pq = q == null ? "" : Analyse.plat(q);
        return documents.findAll().stream()
                .filter(d -> Acces.admin(u) || Objects.equals(d.getDeposeParId(), u.getId()))
                .filter(d -> statut == null || d.getStatut() == statut)
                .filter(d -> type == null || d.getType() == type)
                .filter(d -> annee == null || annee.equals(d.getAnnee()))
                .filter(d -> pq.isEmpty() || Analyse.plat(d.getTitre() + " " + d.getAuteursTexte() + " " + d.getNomFichier()).contains(pq))
                .sorted(Comparator.comparing(DocumentRecherche::getId).reversed())
                .map(d -> new Ligne(d.getId(), d.getTitre(), d.getAuteursTexte(), d.getAnnee(), d.getType().name(), d.getStatut().name(),
                        d.getVisibilite().name(), d.getLangue(), d.getNbPages(), d.getNbPassages(), d.getDeposePar(), d.getDeposeLe(),
                        d.getMessageErreur(), d.getResume() != null && (d.getOrigineResume() != OrigineResume.EXTRACTIF || d.getStatut() == Statut.PUBLIE),
                        d.getMotsCles().size(), d.getAxeIds().size(), d.getVersion()))
                .toList();
    }

    /** Dépôt de 1 à 20 fichiers, avec type et fiche de rattachement facultatifs. Chaque fichier est traité indépendamment. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> deposer(@RequestParam("fichiers") List<MultipartFile> fichiers, @RequestParam(required = false) Type type,
                                       @RequestParam(required = false) Long publicationId, @RequestParam(required = false) Long theseId,
                                       @RequestParam(required = false) Long masterId) throws IOException {
        Utilisateur u = deposant();
        if (fichiers.size() > 20) throw new IllegalArgumentException("20 fichiers au plus par lot.");
        List<DocumentService.Depot> ok = new ArrayList<>();
        List<String> erreurs = new ArrayList<>();
        for (MultipartFile f : fichiers) {
            try {
                ok.add(service.deposer(f.getOriginalFilename(), f.getBytes(), new DocumentService.Rattachement(type,
                        fichiers.size() == 1 ? publicationId : null, fichiers.size() == 1 ? theseId : null, fichiers.size() == 1 ? masterId : null), u));
            } catch (IllegalArgumentException | IllegalStateException e) {
                erreurs.add(e.getMessage());
            }
        }
        return Map.of("deposes", ok, "erreurs", erreurs);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public Detail detail(@PathVariable Long id) {
        Utilisateur u = deposant();
        DocumentRecherche d = autorise(id, u);
        List<AxeScore> ax = new ArrayList<>();
        if (d.getAxesProposes() != null)
            for (String s : d.getAxesProposes().split(";")) {
                String[] p = s.split(":");
                if (p.length == 2) ax.add(new AxeScore(Long.parseLong(p[0]), Double.parseDouble(p[1])));
            }
        Map<String, String> conf = new LinkedHashMap<>();
        if (d.getConfiances() != null) for (String s : d.getConfiances().split(";")) { String[] p = s.split(":"); if (p.length == 2) conf.put(p[0], p[1]); }
        Map<String, Object> extrait = new LinkedHashMap<>();
        try { if (d.getMetadonneesExtraites() != null) extrait = json.readValue(d.getMetadonneesExtraites(), LinkedHashMap.class); } catch (Exception ignored) {}
        Map<String, Object> fiche = new LinkedHashMap<>();
        if (d.getPublicationId() != null) publications.findById(d.getPublicationId()).ifPresent(p -> {
            fiche.put("nature", "Publication"); fiche.put("titre", p.getTitre()); fiche.put("auteurs", p.getAuteursTexte());
            fiche.put("annee", p.getAnnee()); fiche.put("doi", p.getDoi()); fiche.put("venue", p.getVenue());
        });
        if (d.getTheseId() != null) theses.findById(d.getTheseId()).ifPresent(t -> {
            fiche.put("nature", "Thèse"); fiche.put("titre", t.getTitre()); fiche.put("annee", t.getAnneeSoutenance());
        });
        List<PassageDoc> ps = passages.findByDocumentIdOrderByOrdre(id);
        return new Detail(d, ax, conf, extrait, fiche, versions.findByDocumentIdOrderByNumeroDesc(id), service.journal(id),
                ps.stream().filter(p -> !p.isBibliographie()).limit(3).toList(), ps.stream().filter(PassageDoc::isBibliographie).count());
    }

    @PutMapping("/{id}")
    @Transactional
    public DocumentRecherche modifier(@PathVariable Long id, @RequestBody Modification m) {
        Utilisateur u = deposant();
        DocumentRecherche d = autorise(id, u);
        if (m.titre() != null) d.setTitre(Analyse.tronquer(m.titre().trim(), 590));
        d.setAuteursTexte(m.auteursTexte());
        d.setAnnee(m.annee());
        d.setDoi(m.doi() == null || m.doi().isBlank() ? null : m.doi().trim());
        d.setVenue(m.venue());
        if (m.type() != null) d.setType(m.type());
        if (m.langue() != null) d.setLangue(m.langue());
        if (m.resume() != null && !Objects.equals(m.resume(), d.getResume())) {
            d.setResume(m.resume());
            d.setOrigineResume(OrigineResume.SAISI);   // relu et modifié par un humain
        }
        d.setResumeAutreLangue(m.resumeAutreLangue());
        d.setLangueResumeAutre(m.langueResumeAutre());
        if (m.motsCles() != null) d.setMotsCles(new ArrayList<>(m.motsCles().stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().limit(20).toList()));
        if (m.axeIds() != null) d.setAxeIds(new ArrayList<>(m.axeIds()));
        if (m.chercheurIds() != null) d.setChercheurIds(new ArrayList<>(m.chercheurIds()));
        if (m.visibilite() != null) {
            if (m.visibilite() == Visibilite.PUBLIC && !Boolean.TRUE.equals(m.attestationDroits()))
                throw new IllegalArgumentException("Sans l'attestation de droits, la visibilité est limitée à « Public – résumé seul » ou « Interne ».");
            d.setVisibilite(m.visibilite());
        }
        d.setEmbargoJusquau(m.embargoJusquau());
        if (m.attestationDroits() != null && m.attestationDroits() != d.isAttestationDroits()) {
            d.setAttestationDroits(m.attestationDroits());
            d.setAttestationLe(m.attestationDroits() ? Instant.now() : null);
        }
        d.setPublicationId(m.publicationId()); d.setTheseId(m.theseId()); d.setMasterId(m.masterId());
        documents.save(d);
        if (d.getStatut() == Statut.PUBLIE) moteur.indexer(d);
        audit.log(u.getEmail(), "DOCUMENT_MODIFICATION", "Document " + id);
        return d;
    }

    @PostMapping("/{id}/publier")
    public DocumentRecherche publier(@PathVariable Long id) {
        Utilisateur u = deposant();
        DocumentRecherche d = autorise(id, u);
        if (!Acces.admin(u) && d.getVisibilite() != Visibilite.INTERNE && d.getVisibilite() != Visibilite.PRIVE)
            Acces.refuser("La publication en accès public est validée par un administrateur.");
        return service.publier(id, u);
    }

    @PostMapping("/{id}/retirer")
    public DocumentRecherche retirer(@PathVariable Long id) {
        Utilisateur u = deposant();
        autorise(id, u);
        return service.retirer(id, u);
    }

    @PostMapping("/{id}/retraiter")
    public Map<String, String> retraiter(@PathVariable Long id) {
        Utilisateur u = deposant();
        DocumentRecherche d = autorise(id, u);
        if (d.getStatut() == Statut.PUBLIE) moteur.retirer(id);
        service.lancer(id);
        audit.log(u.getEmail(), "DOCUMENT_RETRAITEMENT", "Document " + id);
        return Map.of("message", "Traitement relancé.");
    }

    @PostMapping(value = "/{id}/version", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DocumentRecherche version(@PathVariable Long id, @RequestParam("fichier") MultipartFile f) throws IOException {
        Utilisateur u = deposant();
        autorise(id, u);
        return service.nouvelleVersion(id, f.getOriginalFilename(), f.getBytes(), u);
    }

    /** « Générer un résumé automatique » : extractif, à relire avant publication. */
    @PostMapping("/{id}/resume-automatique")
    @Transactional(readOnly = true)
    public Map<String, String> resumeAuto(@PathVariable Long id) {
        DocumentRecherche d = autorise(id, deposant());
        StringBuilder sb = new StringBuilder();
        for (PassageDoc p : passages.findByDocumentIdOrderByOrdre(id)) if (!p.isBibliographie() && sb.length() < 40000) sb.append(p.getTexte()).append(' ');
        String r = enrichisseur.resumeExtractif(sb.toString(), d.getLangue(), 4);
        return Map.of("resume", r == null ? "" : r, "origine", "EXTRACTIF");
    }

    @GetMapping("/{id}/fichier")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> fichier(@PathVariable Long id, @RequestParam(required = false) Integer version) {
        Utilisateur u = deposant();
        DocumentRecherche d = autorise(id, u);
        String chemin = d.getCheminFichier();
        String nom = d.getNomFichier();
        if (version != null) {
            DocumentVersion v = versions.findByDocumentIdOrderByNumeroDesc(id).stream().filter(x -> x.getNumero() == version).findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Version introuvable"));
            chemin = v.getChemin(); nom = v.getNomFichier();
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(d.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(nom, StandardCharsets.UTF_8).build().toString())
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; sandbox")
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(chemin));
    }

    @PostMapping("/lot")
    public ResultatLot lot(@RequestBody Lot lot) {
        Utilisateur u = deposant();
        List<String> erreurs = new ArrayList<>();
        int n = 0;
        for (Long id : lot.ids() == null ? List.<Long>of() : lot.ids()) {
            try {
                DocumentRecherche d = autorise(id, u);
                switch (lot.action()) {
                    case "VISIBILITE" -> {
                        if (lot.visibilite() == Visibilite.PUBLIC && !d.isAttestationDroits()) throw new IllegalArgumentException("attestation de droits manquante");
                        d.setVisibilite(lot.visibilite()); documents.save(d);
                        if (d.getStatut() == Statut.PUBLIE) moteur.indexer(d);
                    }
                    case "PUBLIER" -> service.publier(id, u);
                    case "RETIRER" -> service.retirer(id, u);
                    case "RETRAITER" -> { if (d.getStatut() == Statut.PUBLIE) moteur.retirer(id); service.lancer(id); }
                    default -> throw new IllegalArgumentException("action inconnue");
                }
                n++;
            } catch (RuntimeException e) {
                erreurs.add("Document " + id + " : " + e.getMessage());
            }
        }
        return new ResultatLot(n, erreurs);
    }

    @GetMapping(value = "/export", produces = "text/csv;charset=UTF-8")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exporter() {
        Utilisateur u = deposant();
        StringBuilder sb = new StringBuilder("﻿id;titre;auteurs;annee;type;langue;statut;visibilite;pages;passages;mots_cles;depose_par;depose_le\n");
        for (DocumentRecherche d : documents.findAll()) {
            if (!Acces.admin(u) && !Objects.equals(d.getDeposeParId(), u.getId())) continue;
            sb.append(String.join(";", List.of(String.valueOf(d.getId()), csv(d.getTitre()), csv(d.getAuteursTexte()), String.valueOf(Objects.toString(d.getAnnee(), "")),
                    d.getType().name(), Objects.toString(d.getLangue(), ""), d.getStatut().name(), d.getVisibilite().name(), String.valueOf(d.getNbPages()),
                    String.valueOf(d.getNbPassages()), csv(String.join(", ", d.getMotsCles())), csv(d.getDeposePar()), String.valueOf(d.getDeposeLe())))).append('\n');
        }
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=documents-limtic.csv")
                .body(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String csv(String s) { return s == null ? "" : "\"" + s.replace("\"", "\"\"") + "\""; }
}

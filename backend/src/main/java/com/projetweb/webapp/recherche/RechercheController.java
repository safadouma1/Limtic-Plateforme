package com.projetweb.webapp.recherche;

import com.projetweb.webapp.model.Chercheur;
import com.projetweb.webapp.model.Domaine;
import com.projetweb.webapp.model.Role;
import com.projetweb.webapp.model.Utilisateur;
import com.projetweb.webapp.rapport.service.AuditService;
import com.projetweb.webapp.recherche.DocumentRecherche.Visibilite;
import com.projetweb.webapp.repository.ChercheurRepository;
import com.projetweb.webapp.repository.DomaineRepository;
import com.projetweb.webapp.repository.UtilisateurRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Pages publiques du moteur de recherche documentaire (Partie 3, §27.1, §27.2, §26.6) :
 * recherche, autocomplétion, fiche détaillée, PDF selon la visibilité, BibTeX, documents similaires, thématiques.
 */
@RestController
@RequestMapping("/api/public")
public class RechercheController {

    public record AxeRef(Long id, String nom) {}
    public record ChercheurRef(Long id, String nom, String prenom) {}
    public record DocResume(Long id, String titre, String auteurs, Integer annee, String type, String langue) {}
    public record Fiche(Long id, String titre, String auteurs, List<ChercheurRef> chercheurs, String type, Integer annee, String langue,
                        String doi, String venue, String resume, String origineResume, String resumeAutreLangue, String langueResumeAutre,
                        List<String> motsCles, List<AxeRef> axes, String tableMatieres, int nbPages, boolean pdfDisponible,
                        String motifPdfIndisponible, String visibilite, java.time.LocalDate embargoJusquau, String citation, String bibtex,
                        Long publicationId, Long theseId, Long masterId, List<DocResume> similaires, List<String> themes, long consultations) {}
    public record Theme(Long id, String nom, String type, long nombre, List<String> motsCles, List<DocResume> recents, String requete) {}
    public record Thematiques(List<Theme> axes, List<Theme> themes, long totalDocuments) {}
    public record Exemple(@NotBlank @Size(max = 20000) String texte) {}
    public record Proche(DocResume document, double similarite) {}

    private final Moteur moteur;
    private final DocumentRechercheRepository documents;
    private final RequeteJournalRepository requetes;
    private final DomaineRepository domaines;
    private final ChercheurRepository chercheurs;
    private final UtilisateurRepository users;
    private final LexiqueService lexique;
    private final AuditService audit;

    public RechercheController(Moteur moteur, DocumentRechercheRepository documents, RequeteJournalRepository requetes,
                               DomaineRepository domaines, ChercheurRepository chercheurs, UtilisateurRepository users,
                               LexiqueService lexique, AuditService audit) {
        this.moteur = moteur; this.documents = documents; this.requetes = requetes; this.domaines = domaines;
        this.chercheurs = chercheurs; this.users = users; this.lexique = lexique; this.audit = audit;
    }

    // ── Droits ─────────────────────────────────────────────────
    record Lecteur(Utilisateur u, boolean membre, boolean admin, Set<Visibilite> visibles) {}

    /** Visiteur : public. Membre du laboratoire : + interne. Administrateur : tout ce qui est publié. */
    Lecteur lecteur() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Utilisateur u = auth == null || auth.getName() == null ? null : users.findByEmailIgnoreCase(auth.getName()).orElse(null);
        boolean admin = u != null && (u.getRole() == Role.ADMIN || u.getRole() == Role.DIRECTEUR);
        boolean membre = admin || u != null && (u.getRole() == Role.CHERCHEUR || u.getRole() == Role.MODERATEUR);
        Set<Visibilite> v = EnumSet.of(Visibilite.PUBLIC, Visibilite.PUBLIC_RESUME);
        if (membre) v.add(Visibilite.INTERNE);
        if (admin) v.add(Visibilite.PRIVE);
        return new Lecteur(u, membre, admin, v);
    }

    // ── Recherche ──────────────────────────────────────────────
    @GetMapping("/recherche")
    @Transactional
    public Moteur.Reponse rechercher(@RequestParam(defaultValue = "") String q, @RequestParam(required = false) String mode,
                                     @RequestParam(required = false) List<String> type, @RequestParam(required = false) Integer anneeMin,
                                     @RequestParam(required = false) Integer anneeMax, @RequestParam(required = false) Long axe,
                                     @RequestParam(required = false) String langue, @RequestParam(required = false) String tri,
                                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int taille,
                                     @RequestParam(required = false) Long chercheur) {
        Lecteur l = lecteur();
        Moteur.Reponse r = moteur.rechercher(new Moteur.Requete(q, mode, type, anneeMin, anneeMax, axe, langue, tri, page, taille, chercheur), l.visibles(), l.membre());
        Long journalId = null;
        if (!r.q().isEmpty() && page == 0) {
            // Requête enregistrée sans identité ni adresse IP (§27.4)
            RequeteJournal j = new RequeteJournal();
            j.setRequete(Analyse.tronquer(r.q().toLowerCase(Locale.ROOT), 290));
            j.setMode(r.mode()); j.setNbResultats((int) r.total()); j.setDureeMs(r.dureeMs());
            journalId = requetes.save(j).getId();
        }
        return new Moteur.Reponse(r.q(), r.mode(), r.resultats(), r.total(), r.dureeMs(), r.page(), r.pages(), r.facettes(), r.suggestions(), journalId);
    }

    /** Clic sur un résultat (taux de clics). */
    @PostMapping("/recherche/clic")
    @Transactional
    public void clic(@RequestParam Long journal) {
        requetes.findById(journal).ifPresent(j -> { j.setClics(j.getClics() + 1); requetes.save(j); });
    }

    @GetMapping("/recherche/suggestions")
    public List<String> suggestions(@RequestParam String prefixe) {
        return moteur.autocompletion(prefixe, lecteur().visibles());
    }

    /** Recherche par document exemple (§26.7) : un résumé ou un extrait collé retrouve les travaux proches. */
    @PostMapping("/recherche/exemple")
    public List<Proche> exemple(@RequestBody @jakarta.validation.Valid Exemple e) {
        return moteur.procheDe(e.texte(), lecteur().visibles(), 10).stream()
                .map(x -> new Proche(resume(x.getKey()), x.getValue())).toList();
    }

    // ── Fiche détaillée ────────────────────────────────────────
    @GetMapping("/documents/{id}")
    @Transactional
    public Fiche fiche(@PathVariable Long id) {
        Lecteur l = lecteur();
        DocumentRecherche d = visible(id, l);
        d.setConsultations(d.getConsultations() + 1);
        documents.save(d);
        Map<Long, String> noms = domaines.findAll().stream().collect(Collectors.toMap(Domaine::getId, Domaine::getNom));
        List<ChercheurRef> ch = d.getChercheurIds().stream().map(c -> chercheurs.findById(c).orElse(null)).filter(Objects::nonNull)
                .map(c -> new ChercheurRef(c.getId(), c.getNom(), c.getPrenom())).toList();
        boolean pdf = Moteur.pdfAutorise(d, l.membre(), l.admin());
        String motif = pdf ? null : d.getEmbargoJusquau() != null && d.getEmbargoJusquau().isAfter(java.time.LocalDate.now())
                ? "Fichier sous embargo jusqu'au " + d.getEmbargoJusquau() + "."
                : d.visibiliteEffective() == Visibilite.PUBLIC_RESUME ? "Seul le résumé est diffusé publiquement (droits de l'éditeur)."
                : "Fichier réservé aux membres du laboratoire.";
        List<String> themes = moteur.conceptsDe(id).entrySet().stream().sorted(Map.Entry.<Long, Integer>comparingByValue().reversed()).limit(6)
                .map(e -> lexique.concept(e.getKey())).filter(Objects::nonNull).map(LexiqueService.Concept::canonique).toList();
        return new Fiche(d.getId(), d.getTitre(), d.getAuteursTexte(), ch, d.getType().name(), d.getAnnee(), d.getLangue(), d.getDoi(), d.getVenue(),
                d.getResume(), d.getOrigineResume() == null ? null : d.getOrigineResume().name(), d.getResumeAutreLangue(), d.getLangueResumeAutre(),
                d.getMotsCles(), d.getAxeIds().stream().filter(noms::containsKey).map(a -> new AxeRef(a, noms.get(a))).toList(),
                d.getTableMatieres(), d.getNbPages(), pdf, motif, d.visibiliteEffective().name(), d.getEmbargoJusquau(),
                citation(d), bibtex(d), d.getPublicationId(), d.getTheseId(), d.getMasterId(),
                moteur.similaires(id, l.visibles(), 5).stream().map(RechercheController::resume).toList(), themes, d.getConsultations());
    }

    @GetMapping("/documents/{id}/pdf")
    @Transactional
    public ResponseEntity<Resource> pdf(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean telecharger) {
        Lecteur l = lecteur();
        DocumentRecherche d = visible(id, l);
        if (!Moteur.pdfAutorise(d, l.membre(), l.admin())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Le fichier de ce document n'est pas diffusé.");
        d.setTelechargements(d.getTelechargements() + 1);
        documents.save(d);
        audit.log(l.u() == null ? "visiteur" : l.u().getEmail(), "DOCUMENT_TELECHARGEMENT", "Document " + id);
        String nom = Analyse.plat(d.getTitre()).replace(' ', '-');
        nom = (nom.length() > 80 ? nom.substring(0, 80) : nom) + (d.getContentType().contains("pdf") ? ".pdf" : ".docx");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(d.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, (telecharger ? ContentDisposition.attachment() : ContentDisposition.inline())
                        .filename(nom, StandardCharsets.UTF_8).build().toString())
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; sandbox")
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(d.getCheminFichier()));
    }

    @GetMapping(value = "/documents/{id}/bibtex", produces = "application/x-bibtex;charset=UTF-8")
    public String bibtexBrut(@PathVariable Long id) { return bibtex(visible(id, lecteur())); }

    private DocumentRecherche visible(Long id, Lecteur l) {
        DocumentRecherche d = documents.findById(id).orElseThrow(() -> new NoSuchElementException("Document introuvable"));
        // Un document non visible est « introuvable » : aucune fuite de son existence
        if (d.getStatut() != DocumentRecherche.Statut.PUBLIE || !l.visibles().contains(d.visibiliteEffective()))
            throw new NoSuchElementException("Document introuvable");
        return d;
    }

    // ── Thématiques (§26.6) ────────────────────────────────────
    @GetMapping("/thematiques")
    public Thematiques thematiques() {
        Lecteur l = lecteur();
        Collection<DocumentRecherche> docs = moteur.publiesVisibles(l.visibles());
        List<Theme> axes = new ArrayList<>();
        for (Domaine a : domaines.findAll()) {
            List<DocumentRecherche> da = docs.stream().filter(d -> d.getAxeIds().contains(a.getId())).toList();
            axes.add(new Theme(a.getId(), a.getNom(), "AXE", da.size(), motsClesFrequents(da, 8), recents(da), null));
        }
        List<Theme> themes = new ArrayList<>();
        for (LexiqueService.Concept c : lexique.tous()) {
            List<DocumentRecherche> dc = docs.stream().filter(d -> moteur.conceptsDe(d.getId()).containsKey(c.id())).toList();
            if (dc.isEmpty()) continue;
            themes.add(new Theme(c.id(), c.canonique(), "THEME", dc.size(), motsClesFrequents(dc, 5), recents(dc), c.canonique()));
        }
        themes.sort(Comparator.comparingLong(Theme::nombre).reversed());
        return new Thematiques(axes, themes, docs.size());
    }

    private static List<String> motsClesFrequents(List<DocumentRecherche> docs, int n) {
        Map<String, Long> c = new HashMap<>();
        Map<String, String> forme = new HashMap<>();
        for (DocumentRecherche d : docs) for (String m : d.getMotsCles()) { String p = Analyse.plat(m); c.merge(p, 1L, Long::sum); forme.putIfAbsent(p, m); }
        return c.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(n).map(e -> forme.get(e.getKey())).toList();
    }

    private static List<DocResume> recents(List<DocumentRecherche> docs) {
        return docs.stream().sorted(Comparator.comparing((DocumentRecherche d) -> d.getAnnee() == null ? 0 : d.getAnnee()).reversed()
                .thenComparing(d -> d.getPublieLe() == null ? java.time.Instant.EPOCH : d.getPublieLe(), Comparator.reverseOrder()))
                .limit(3).map(RechercheController::resume).toList();
    }

    static DocResume resume(DocumentRecherche d) {
        return new DocResume(d.getId(), d.getTitre(), d.getAuteursTexte(), d.getAnnee(), d.getType().name(), d.getLangue());
    }

    // ── Références ─────────────────────────────────────────────
    static String citation(DocumentRecherche d) {
        StringBuilder sb = new StringBuilder();
        if (d.getAuteursTexte() != null) sb.append(d.getAuteursTexte()).append(". ");
        sb.append(d.getTitre()).append(". ");
        if (d.getVenue() != null && !d.getVenue().isBlank()) sb.append(d.getVenue()).append(", ");
        else if (d.getType() == DocumentRecherche.Type.THESE) sb.append("Thèse de doctorat, Université de Tunis El Manar, ");
        else if (d.getType() == DocumentRecherche.Type.MEMOIRE_MASTERE) sb.append("Mémoire de mastère de recherche, ISI, Université de Tunis El Manar, ");
        if (d.getAnnee() != null) sb.append(d.getAnnee()).append('.');
        if (d.getDoi() != null && !d.getDoi().isBlank()) sb.append(" https://doi.org/").append(d.getDoi());
        return sb.toString().trim();
    }

    static String bibtex(DocumentRecherche d) {
        String type = switch (d.getType()) {
            case ARTICLE_JOURNAL -> "article"; case CONFERENCE -> "inproceedings"; case CHAPITRE -> "incollection";
            case THESE -> "phdthesis"; case MEMOIRE_MASTERE -> "mastersthesis"; case RAPPORT -> "techreport"; default -> "misc";
        };
        String premier = d.getAuteursTexte() == null ? "limtic" : Analyse.plat(d.getAuteursTexte()).split(" ")[0];
        String cle = premier + (d.getAnnee() == null ? "" : d.getAnnee()) + "_" + d.getId();
        StringBuilder sb = new StringBuilder("@").append(type).append('{').append(cle).append(",\n");
        champ(sb, "title", d.getTitre());
        champ(sb, "author", d.getAuteursTexte());
        champ(sb, type.equals("article") ? "journal" : type.equals("inproceedings") || type.equals("incollection") ? "booktitle" : "note", d.getVenue());
        if (type.endsWith("thesis")) champ(sb, "school", "Université de Tunis El Manar");
        champ(sb, "year", d.getAnnee() == null ? null : d.getAnnee().toString());
        champ(sb, "doi", d.getDoi());
        champ(sb, "keywords", String.join(", ", d.getMotsCles()));
        return sb.append("}\n").toString();
    }

    private static void champ(StringBuilder sb, String k, String v) {
        if (v == null || v.isBlank()) return;
        sb.append("  ").append(k).append(" = {").append(v.replace("{", "\\{").replace("}", "\\}")).append("},\n");
    }
}

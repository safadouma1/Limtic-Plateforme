package com.projetweb.webapp.recherche;

import com.projetweb.webapp.model.Utilisateur;
import com.projetweb.webapp.rapport.service.Acces;
import com.projetweb.webapp.rapport.service.AuditService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Administration du moteur (§27.3, §27.4, chapitre 31) : lexique thématique, paramètres (super-administrateur),
 * état des index et réindexation, statistiques de recherche, couverture, évaluation de la qualité.
 */
@RestController
@RequestMapping("/api/admin/moteur")
public class MoteurAdminController {

    public record TermeRequete(@NotBlank String canonique, String variantes, Long axeId) {}
    public record Compte(String valeur, long nombre) {}
    public record Statistiques(long requetes, long requetesSansResultat, double tauxClics, double tempsMoyenMs, double tempsP95Ms,
                               List<Compte> frequentes, List<Compte> sansResultat, List<Compte> modes, List<Compte> plusConsultes,
                               List<Compte> plusTelecharges) {}
    public record Couverture(long total, long publies, long aVerifier, long enEchec, long enTraitement, long retires,
                             double partResumeValide, double partMotsCles, double partAxes, List<Compte> echecs) {}

    private final TermeLexiqueRepository termes;
    private final LexiqueService lexique;
    private final ParametresMoteurRepository parametres;
    private final Moteur moteur;
    private final RequeteJournalRepository requetes;
    private final DocumentRechercheRepository documents;
    private final Evaluation evaluation;
    private final Acces acces;
    private final AuditService audit;

    public MoteurAdminController(TermeLexiqueRepository termes, LexiqueService lexique, ParametresMoteurRepository parametres, Moteur moteur,
                                 RequeteJournalRepository requetes, DocumentRechercheRepository documents, Evaluation evaluation,
                                 Acces acces, AuditService audit) {
        this.termes = termes; this.lexique = lexique; this.parametres = parametres; this.moteur = moteur; this.requetes = requetes;
        this.documents = documents; this.evaluation = evaluation; this.acces = acces; this.audit = audit;
    }

    // ── Lexique thématique ─────────────────────────────────────
    @GetMapping("/lexique")
    public List<TermeLexique> lexique() { return termes.findAll().stream().sorted(Comparator.comparing(t -> Analyse.plat(t.getCanonique()))).toList(); }

    @PostMapping("/lexique")
    @Transactional
    public TermeLexique ajouter(@RequestBody @jakarta.validation.Valid TermeRequete r) {
        TermeLexique t = termes.save(new TermeLexique(r.canonique().trim(), nettoyer(r.variantes()), r.axeId()));
        lexique.recharger();
        return t;
    }

    @PutMapping("/lexique/{id}")
    @Transactional
    public TermeLexique modifier(@PathVariable Long id, @RequestBody @jakarta.validation.Valid TermeRequete r) {
        TermeLexique t = termes.findById(id).orElseThrow(() -> new NoSuchElementException("Terme introuvable"));
        t.setCanonique(r.canonique().trim()); t.setVariantes(nettoyer(r.variantes())); t.setAxeId(r.axeId());
        termes.save(t);
        lexique.recharger();
        return t;
    }

    @DeleteMapping("/lexique/{id}")
    @Transactional
    public void supprimer(@PathVariable Long id) { termes.deleteById(id); lexique.recharger(); }

    /** Import CSV « canonique;variante1|variante2;idAxe » (une ligne par terme ; les termes existants sont complétés). */
    @PostMapping(value = "/lexique/import", consumes = "multipart/form-data")
    @Transactional
    public Map<String, Object> importer(@RequestParam("fichier") MultipartFile f) throws IOException {
        int ajoutes = 0, modifies = 0;
        List<String> erreurs = new ArrayList<>();
        String[] lignes = new String(f.getBytes(), StandardCharsets.UTF_8).replace("﻿", "").split("\\r?\\n");
        Map<String, TermeLexique> existants = termes.findAll().stream().collect(Collectors.toMap(t -> Analyse.plat(t.getCanonique()), t -> t, (a, b) -> a));
        for (int i = 0; i < lignes.length; i++) {
            String l = lignes[i].trim();
            if (l.isEmpty() || (i == 0 && l.toLowerCase().startsWith("canonique"))) continue;
            String[] c = l.split(";", -1);
            if (c[0].isBlank()) { erreurs.add("Ligne " + (i + 1) + " : terme canonique manquant"); continue; }
            Long axe = null;
            try { if (c.length > 2 && !c[2].isBlank()) axe = Long.parseLong(c[2].trim()); } catch (NumberFormatException e) { erreurs.add("Ligne " + (i + 1) + " : axe invalide"); continue; }
            TermeLexique t = existants.get(Analyse.plat(c[0]));
            if (t == null) { termes.save(new TermeLexique(c[0].trim(), nettoyer(c.length > 1 ? c[1] : null), axe)); ajoutes++; }
            else {
                Set<String> v = new LinkedHashSet<>(t.toutesFormes().subList(1, t.toutesFormes().size()));
                if (c.length > 1) for (String x : c[1].split("\\|")) if (!x.isBlank()) v.add(x.trim());
                t.setVariantes(String.join("|", v));
                if (axe != null) t.setAxeId(axe);
                termes.save(t); modifies++;
            }
        }
        lexique.recharger();
        return Map.of("ajoutes", ajoutes, "modifies", modifies, "erreurs", erreurs);
    }

    private static String nettoyer(String v) {
        if (v == null) return null;
        return Arrays.stream(v.split("[|\\n]")).map(String::trim).filter(s -> !s.isEmpty()).distinct().collect(Collectors.joining("|"));
    }

    // ── Paramètres et index ────────────────────────────────────
    @GetMapping("/parametres")
    public ParametresMoteur parametres() { acces.admin(); return moteur.parametres(); }

    /** Réservé au super-administrateur (directeur). Les paramètres de l'espace sémantique sont pris en compte à la réindexation. */
    @PutMapping("/parametres")
    @Transactional
    public ParametresMoteur enregistrer(@RequestBody ParametresMoteur p) {
        Utilisateur u = acces.directeur();
        p.setId(1L);
        if (p.getKRrf() < 1 || p.getTaillePassage() < 100 || p.getTaillePassage() > 600 || p.getChevauchement() < 0 || p.getChevauchement() > 50
                || p.getDimensions() < 10 || p.getDimensions() > 400 || p.getPoidsLexical() < 0 || p.getPoidsLexical() > 1)
            throw new IllegalArgumentException("Paramètres hors limites (k ≥ 1, passages de 100 à 600 mots, chevauchement de 0 à 50 %, 10 à 400 dimensions, poids lexical de 0 à 1).");
        parametres.save(p);
        audit.log(u.getEmail(), "MOTEUR_PARAMETRES", "Fusion " + p.getFusion() + ", k=" + p.getKRrf() + ", seuil sémantique " + p.getSeuilSemantique());
        return p;
    }

    @GetMapping("/etat")
    public Moteur.Etat etat() { acces.admin(); return moteur.etat(); }

    @PostMapping("/reindexer")
    public Moteur.Etat reindexer() {
        Utilisateur u = acces.admin();
        moteur.reconstruire();
        audit.log(u.getEmail(), "MOTEUR_REINDEXATION", "Reconstruction complète des index lexical et sémantique");
        return moteur.etat();
    }

    // ── Pilotage (§27.4) ───────────────────────────────────────
    @GetMapping("/statistiques")
    @Transactional(readOnly = true)
    public Statistiques statistiques(@RequestParam(defaultValue = "90") int jours) {
        acces.admin();
        List<RequeteJournal> l = requetes.findByDateAfter(Instant.now().minus(jours, ChronoUnit.DAYS));
        long sans = l.stream().filter(r -> r.getNbResultats() == 0).count();
        double clics = l.isEmpty() ? 0 : l.stream().filter(r -> r.getClics() > 0).count() / (double) l.size();
        List<Long> durees = l.stream().map(RequeteJournal::getDureeMs).sorted().toList();
        double p95 = durees.isEmpty() ? 0 : durees.get(Math.min(durees.size() - 1, (int) Math.ceil(durees.size() * 0.95) - 1));
        List<DocumentRecherche> docs = documents.findByStatut(DocumentRecherche.Statut.PUBLIE);
        return new Statistiques(l.size(), sans, Math.round(clics * 1000) / 1000.0, Math.round(l.stream().mapToLong(RequeteJournal::getDureeMs).average().orElse(0) * 10) / 10.0, p95,
                top(l.stream().map(RequeteJournal::getRequete).toList()),
                top(l.stream().filter(r -> r.getNbResultats() == 0).map(RequeteJournal::getRequete).toList()),
                top(l.stream().map(RequeteJournal::getMode).toList()),
                docs.stream().sorted(Comparator.comparingLong(DocumentRecherche::getConsultations).reversed()).limit(10)
                        .map(d -> new Compte(d.getTitre(), d.getConsultations())).toList(),
                docs.stream().sorted(Comparator.comparingLong(DocumentRecherche::getTelechargements).reversed()).limit(10)
                        .map(d -> new Compte(d.getTitre(), d.getTelechargements())).toList());
    }

    private static List<Compte> top(List<String> l) {
        return l.stream().filter(Objects::nonNull).collect(Collectors.groupingBy(x -> x, Collectors.counting())).entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(15).map(e -> new Compte(e.getKey(), e.getValue())).toList();
    }

    @GetMapping("/couverture")
    @Transactional(readOnly = true)
    public Couverture couverture() {
        acces.admin();
        List<DocumentRecherche> all = documents.findAll();
        List<DocumentRecherche> pub = all.stream().filter(d -> d.getStatut() == DocumentRecherche.Statut.PUBLIE).toList();
        double n = Math.max(1, pub.size());
        return new Couverture(all.size(), pub.size(), compte(all, DocumentRecherche.Statut.A_VERIFIER), compte(all, DocumentRecherche.Statut.ECHEC),
                compte(all, DocumentRecherche.Statut.EN_TRAITEMENT), compte(all, DocumentRecherche.Statut.RETIRE),
                arr(pub.stream().filter(d -> d.getResume() != null && !d.getResume().isBlank()).count() / n),
                arr(pub.stream().filter(d -> !d.getMotsCles().isEmpty()).count() / n),
                arr(pub.stream().filter(d -> !d.getAxeIds().isEmpty()).count() / n),
                all.stream().filter(d -> d.getStatut() == DocumentRecherche.Statut.ECHEC).map(d -> new Compte(d.getNomFichier() + " : " + d.getMessageErreur(), d.getId())).toList());
    }

    private static long compte(List<DocumentRecherche> l, DocumentRecherche.Statut s) { return l.stream().filter(d -> d.getStatut() == s).count(); }
    private static double arr(double x) { return Math.round(x * 1000) / 1000.0; }

    @GetMapping("/evaluation")
    public Evaluation.Rapport evaluation() { acces.admin(); return evaluation.evaluer(); }

    /** Purge des requêtes de plus de 12 mois (§27.4). */
    @PostMapping("/journal/purge")
    @Transactional
    public Map<String, String> purger() {
        acces.admin();
        requetes.deleteByDateBefore(Instant.now().minus(365, ChronoUnit.DAYS));
        return Map.of("message", "Requêtes de plus de 12 mois supprimées.");
    }
}

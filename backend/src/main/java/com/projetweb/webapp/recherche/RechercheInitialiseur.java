package com.projetweb.webapp.recherche;

import com.projetweb.webapp.model.Domaine;
import com.projetweb.webapp.model.Publication;
import com.projetweb.webapp.rapport.model.MasterSoutenu;
import com.projetweb.webapp.rapport.model.Production;
import com.projetweb.webapp.rapport.model.These;
import com.projetweb.webapp.rapport.repo.MasterSoutenuRepository;
import com.projetweb.webapp.rapport.repo.ProductionRepository;
import com.projetweb.webapp.rapport.repo.TheseRepository;
import com.projetweb.webapp.recherche.DocumentRecherche.*;
import com.projetweb.webapp.repository.DomaineRepository;
import com.projetweb.webapp.repository.PublicationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

/**
 * Démarrage du moteur : paramètres par défaut, lexique thématique initial (constitué à partir des mots-clés des
 * publications 2025, §25.5), corpus d'essai (base vide et SEED_DEMO_DATA=true), puis construction des index.
 */
@Component
@Order(20)
public class RechercheInitialiseur implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(RechercheInitialiseur.class);

    private final ParametresMoteurRepository parametres;
    private final TermeLexiqueRepository termes;
    private final LexiqueService lexique;
    private final Moteur moteur;
    private final DocumentService service;
    private final DocumentRechercheRepository documents;
    private final DomaineRepository domaines;
    private final PublicationRepository publications;
    private final TheseRepository theses;
    private final MasterSoutenuRepository masters;
    private final ProductionRepository productions;
    private final boolean seed;

    public RechercheInitialiseur(ParametresMoteurRepository parametres, TermeLexiqueRepository termes, LexiqueService lexique, Moteur moteur,
                                 DocumentService service, DocumentRechercheRepository documents, DomaineRepository domaines,
                                 PublicationRepository publications, TheseRepository theses, MasterSoutenuRepository masters,
                                 ProductionRepository productions, @Value("${app.seed.enabled}") boolean seed) {
        this.parametres = parametres; this.termes = termes; this.lexique = lexique; this.moteur = moteur; this.service = service;
        this.documents = documents; this.domaines = domaines; this.publications = publications; this.theses = theses;
        this.masters = masters; this.productions = productions; this.seed = seed;
    }

    @Override
    public void run(String... args) throws Exception {
        if (parametres.findById(1L).isEmpty()) parametres.save(new ParametresMoteur());
        if (termes.count() == 0) chargerLexique();
        lexique.recharger();
        moteur.reconstruire();
        if (seed && documents.count() == 0 && publications.count() > 0) corpus();
    }

    private void chargerLexique() throws Exception {
        Map<String, Long> axes = new HashMap<>();
        for (Domaine d : domaines.findAll()) {
            String n = Analyse.plat(d.getNom());
            if (n.startsWith("modelisation")) axes.put("optim", d.getId());
            else if (n.startsWith("reconnaissance")) axes.put("image", d.getId());
            else if (n.startsWith("indexation")) axes.put("index", d.getId());
            else if (n.startsWith("intelligence")) axes.put("ia", d.getId());
        }
        try (InputStream in = new ClassPathResource("recherche/lexique.csv").getInputStream()) {
            String[] l = new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\r?\\n");
            for (int i = 1; i < l.length; i++) {
                String[] c = l[i].split(";", -1);
                if (c.length < 2 || c[0].isBlank()) continue;
                termes.save(new TermeLexique(c[0].trim(), c[1].trim(), c.length > 2 ? axes.get(c[2].trim()) : null));
            }
        }
        log.info("Lexique thématique initial : {} termes (français, anglais, sigles).", termes.count());
    }

    /** Corpus d'essai : chaque PDF est déposé puis traité par le pipeline, comme un dépôt depuis le back-office. */
    private void corpus() {
        long t0 = System.currentTimeMillis();
        List<Notices.Notice> nMasters = Notices.lire("donnees-essai/2025/notices-masters.csv");
        List<Notices.Notice> nPubs = Notices.lire("donnees-essai/2025/notices.csv");
        List<String> textes = new ArrayList<>();
        record Depot(byte[] pdf, String nom, DocumentService.Rattachement r, Visibilite v, LocalDate embargo, Type type, String venue, Integer annee, String auteurs) {}
        List<Depot> depots = new ArrayList<>();

        for (Publication p : publications.findAll()) {
            if (p.getResume() == null || p.getResume().isBlank()) continue;
            depots.add(new Depot(CorpusDemo.notice(p.getTitre(), p.getAuteursTexte(), p.getVenue(), p.getAnnee(), p.getResume(), p.getMotsCles(), false),
                    "publication-" + p.getId() + ".pdf", new DocumentService.Rattachement(null, p.getId(), null, null), Visibilite.PUBLIC, null, null, null, null, null));
            textes.add(p.getTitre() + " " + p.getResume());
        }
        for (Production c : productions.findByNature(Production.Nature.CHAPITRE)) {
            Optional<Notices.Notice> n = Notices.pour(nPubs, c.getTitre());
            if (n.isEmpty()) continue;
            depots.add(new Depot(CorpusDemo.notice(c.getTitre(), c.getAuteursTexte(), c.getEdition() + " (" + c.getEditeur() + ")", c.getAnnee(), n.get().resume(), n.get().motsCles(), false),
                    "chapitre-" + c.getId() + ".pdf", new DocumentService.Rattachement(Type.CHAPITRE, null, null, null), Visibilite.PUBLIC, null,
                    Type.CHAPITRE, c.getEdition() + " (" + c.getEditeur() + ")", c.getAnnee(), c.getAuteursTexte()));
            textes.add(c.getTitre() + " " + n.get().resume());
        }
        boolean premiere = true;
        for (These t : theses.findAll()) {
            if (t.getSujet() == null || t.getSujet().length() < 100) continue;
            boolean embargo = premiere && Analyse.plat(t.getTitre()).startsWith("allocation dynamique");
            if (embargo) premiere = false;
            depots.add(new Depot(CorpusDemo.these(t.getTitre(), t.getEncadrantsTexte(), t.getAnneeSoutenance(), t.getSujet()),
                    "these-" + t.getId() + ".pdf", new DocumentService.Rattachement(Type.THESE, null, t.getId(), null),
                    Visibilite.PUBLIC, embargo ? LocalDate.now().plusMonths(12) : null, null, null, null, null));
            textes.add(t.getTitre() + " " + t.getSujet());
        }
        int i = 0;
        for (MasterSoutenu m : masters.findAll()) {
            Optional<Notices.Notice> n = Notices.pour(nMasters, m.getSujet());
            if (n.isEmpty()) continue;
            boolean fr = Analyse.FR.equals(Analyse.langue(n.get().resume()));
            // Confidentialité de démonstration : quelques mémoires internes ou privés (§23.2)
            Visibilite v = i % 5 == 1 ? Visibilite.INTERNE : i % 7 == 3 ? Visibilite.PRIVE : Visibilite.PUBLIC_RESUME;
            i++;
            depots.add(new Depot(CorpusDemo.memoire(m.getSujet().replace("\"", ""), m.getEncadrantsTexte(), m.getAnneeSoutenance(), n.get().resume(), n.get().motsCles(), fr),
                    "memoire-" + m.getId() + ".pdf", new DocumentService.Rattachement(Type.MEMOIRE_MASTERE, null, null, m.getId()), v, null, null, null, null, null));
            textes.add(m.getSujet() + " " + n.get().resume());
        }
        // Statistiques de rareté provisoires (mots-clés automatiques) avant la première construction des index
        moteur.prechauffer(textes);
        Map<Long, Depot> ids = new LinkedHashMap<>();
        for (Depot d : depots) ids.put(service.deposer(d.nom(), d.pdf(), d.r(), null).id(), d);
        service.attendre();
        int publies = 0;
        for (var e : ids.entrySet()) {
            DocumentRecherche d = documents.findById(e.getKey()).orElseThrow();
            if (d.getStatut() != Statut.A_VERIFIER) { log.warn("Corpus : document {} en statut {} ({})", d.getId(), d.getStatut(), d.getMessageErreur()); continue; }
            Depot x = e.getValue();
            if (x.venue() != null) d.setVenue(x.venue());
            if (x.annee() != null) d.setAnnee(x.annee());
            if (x.auteurs() != null) d.setAuteursTexte(x.auteurs());
            d.setVisibilite(x.v());
            d.setAttestationDroits(x.v() == Visibilite.PUBLIC);
            d.setAttestationLe(x.v() == Visibilite.PUBLIC ? java.time.Instant.now() : null);
            d.setEmbargoJusquau(x.embargo());
            d.setStatut(Statut.PUBLIE);
            d.setPublieLe(java.time.Instant.now());
            documents.save(d);
            publies++;
        }
        moteur.reconstruire();
        log.info("Corpus d'essai du moteur de recherche : {} documents déposés, traités et publiés ({} ms).", publies, System.currentTimeMillis() - t0);
    }
}

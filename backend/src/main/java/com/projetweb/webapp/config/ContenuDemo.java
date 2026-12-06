package com.projetweb.webapp.config;

import com.projetweb.webapp.model.Chercheur;
import com.projetweb.webapp.model.Domaine;
import com.projetweb.webapp.model.Publication;
import com.projetweb.webapp.rapport.model.Evenement;
import com.projetweb.webapp.rapport.model.Projet;
import com.projetweb.webapp.rapport.repo.EvenementRepository;
import com.projetweb.webapp.rapport.repo.ProjetRepository;
import com.projetweb.webapp.rapport.service.Texte;
import com.projetweb.webapp.repository.ChercheurRepository;
import com.projetweb.webapp.repository.DomaineRepository;
import com.projetweb.webapp.repository.PublicationRepository;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Contenu du site au premier démarrage : fiches des projets (présentation du LIMTIC, juin 2024, et rapport 2025),
 * biographies et spécialités des chercheurs déduites de leurs données (grade, établissement, axe, mots-clés de
 * leurs publications), événement de collaboration internationale. Tout reste modifiable dans l'administration.
 */
@Component
public class ContenuDemo {

    private final ProjetRepository projets;
    private final ChercheurRepository chercheurs;
    private final PublicationRepository publications;
    private final DomaineRepository domaines;
    private final EvenementRepository evenements;

    public ContenuDemo(ProjetRepository projets, ChercheurRepository chercheurs, PublicationRepository publications,
                       DomaineRepository domaines, EvenementRepository evenements) {
        this.projets = projets; this.chercheurs = chercheurs; this.publications = publications; this.domaines = domaines; this.evenements = evenements;
    }

    private record FicheProjet(String debutIntitule, String acronyme, String axe, String partenaires, String description, String[] membres) {}

    public void appliquer(Map<String, Domaine> axes) {
        List<FicheProjet> fiches = List.of(
                new FicheProjet("Explainable AI for Mammography", "XAI-Mammo", "image", "Hôpital Aziza Othmana (convention 2025)",
                        "Ce projet développe des méthodes d'intelligence artificielle explicable pour l'aide au diagnostic du cancer du sein "
                                + "à partir de mammographies : prédiction des attributs du lexique BI-RADS, cartes de saillance et explications "
                                + "visuelles compréhensibles par les radiologues.",
                        new String[]{"BARHOUMI", "BAAZAOUI", "LOUKIL"}),
                new FicheProjet("Sustainable Antimicrobial Packaging", "SAPHIRA", "ia", "Italie, Espagne, Tunisie, Égypte et Turquie",
                        "Projet PRIMA (Partnership on Research and Innovation in the Mediterranean Area), domaine santé, 2024-2027 : "
                                + "emballages antimicrobiens durables fondés sur une approche intelligente et renouvelable. "
                                + "Le LIMTIC y apporte ses compétences en intelligence artificielle et en analyse de données.",
                        new String[]{}),
                new FicheProjet("Smart Integrated Platform For Precision Farming", "SI(PF)2-AI", "image", "Incheon University (Corée du Sud)",
                        "Projet bilatéral Tunisie – Corée du Sud (2022-2025), domaine agriculture : plateforme intégrée d'agriculture de "
                                + "précision fondée sur l'intelligence artificielle, avec suivi des cultures par l'Internet des objets, "
                                + "analyse d'images et récolte intelligente (jeu de données Deglet Nour).",
                        new String[]{"GHAZOUANI", "BARHOUMI", "BAHROUN"}),
                new FicheProjet("A Trustworthy eXplainable Artificial Intelligence", "TAISMA", "image", null,
                        "Système d'analyse des mammographies fondé sur une intelligence artificielle explicable et digne de confiance : "
                                + "classification, recherche d'images par le contenu et fusion des vues CC et MLO pour l'aide à la décision.",
                        new String[]{"BAAZAOUI", "BARHOUMI"}),
                new FicheProjet("Universal Autonomous Machines", "UAM", "ia", null,
                        "Projet consacré aux machines autonomes : perception, prise de décision et commande par apprentissage, "
                                + "en lien avec les travaux du laboratoire sur les drones et les systèmes multi-agents.",
                        new String[]{}));
        for (Projet p : projets.findAll()) {
            String n = Texte.norm(p.getIntitule());
            fiches.stream().filter(f -> n.startsWith(Texte.norm(f.debutIntitule()))).findFirst().ifPresent(f -> {
                if (p.getAcronyme() == null) p.setAcronyme(f.acronyme());
                if (p.getDescription() == null) p.setDescription(f.description());
                if (p.getPartenaires() == null) p.setPartenaires(f.partenaires());
                if (p.getAxeId() == null && axes.get(f.axe()) != null) p.setAxeId(axes.get(f.axe()).getId());
                if (p.getMembreIds().isEmpty())
                    for (String nom : f.membres())
                        chercheurs.findAll().stream().filter(c -> nom.equalsIgnoreCase(c.getNom())).map(Chercheur::getId).findFirst()
                                .filter(id -> !id.equals(p.getCoordinateurId())).ifPresent(id -> p.getMembreIds().add(id));
                projets.save(p);
            });
        }

        // Biographies et spécialités : uniquement à partir des données du laboratoire
        for (Chercheur c : chercheurs.findAll()) {
            List<Publication> pubs = publications.findByChercheur(c.getId());
            List<String> themes = motsCles(pubs, 4);
            if ((c.getSpecialite() == null || c.getSpecialite().isBlank()) && !themes.isEmpty())
                c.setSpecialite(String.join(", ", themes.subList(0, Math.min(3, themes.size()))));
            if (c.getBiographie() == null || c.getBiographie().isBlank()) {
                StringBuilder b = new StringBuilder();
                b.append(c.getPrenom()).append(' ').append(c.getNom());
                if (c.getGrade() != null) b.append(" est ").append(c.getGrade().toLowerCase(Locale.FRENCH));
                if (c.getEtablissement() != null) {
                    String e = titre(c.getEtablissement());
                    b.append("AEIOUÉÈ".indexOf(e.charAt(0)) >= 0 ? " à l'" : " à la ").append(e);
                }
                if (c.getUniversite() != null) b.append(" (").append(titre(c.getUniversite())).append(')');
                b.append(". Membre du laboratoire LIMTIC");
                if (c.getDomaine() != null) b.append(", ses travaux relèvent de l'axe « ").append(c.getDomaine().getNom()).append(" »");
                b.append('.');
                if (!themes.isEmpty()) b.append(" Ses publications récentes portent notamment sur : ").append(String.join(", ", themes)).append('.');
                if (!pubs.isEmpty()) b.append(" ").append(pubs.size()).append(pubs.size() > 1 ? " publications" : " publication")
                        .append(" en 2025 dans des revues et conférences internationales.");
                c.setBiographie(b.toString());
            }
            chercheurs.save(c);
        }

        // Collaboration internationale (présentation du LIMTIC à Jeju, 4 octobre 2024) : hors rapport 2025
        if (evenements.findAll().stream().noneMatch(e -> e.getTitre().contains("Jeju"))) {
            Evenement e = new Evenement();
            e.setTitre("Présentation du LIMTIC à Jeju National University (Corée du Sud)");
            e.setType(Evenement.Type.SEMINAIRE);
            e.setDateDebut(LocalDate.of(2024, 10, 4));
            e.setDateFin(LocalDate.of(2024, 10, 4));
            e.setAnnee(2024);
            e.setLieu("Jeju National University, Corée du Sud");
            e.setOrganisateurs("Jeju National University et LIMTIC");
            e.setOrganiseParLabo(false);
            e.setDescription("Présentation du laboratoire (équipe, production scientifique, collaborations et thèmes de recherche : vision par "
                    + "ordinateur et imagerie 3D, représentation des connaissances et apprentissage, indexation d'images et de vidéos par le "
                    + "contenu, imagerie médicale et télédétection) dans le cadre de la coopération Tunisie – Corée du Sud (projet SI(PF)2-AI).");
            List<Evenement.Intervenant> intervenants = new ArrayList<>();
            for (String[] i : new String[][]{{"Mohamed Sahbi Bahroun", "LIMTIC, ISI"}, {"Walid Barhoumi", "LIMTIC, ENICarthage"}, {"Haythem Ghazouani", "LIMTIC, ENICarthage"}}) {
                Evenement.Intervenant x = new Evenement.Intervenant();
                x.setNom(i[0]); x.setAffiliation(i[1]); x.setTitreIntervention("Research Lab LIMTIC");
                intervenants.add(x);
            }
            e.setIntervenants(intervenants);
            evenements.save(e);
        }
    }

    private static List<String> motsCles(List<Publication> pubs, int n) {
        Map<String, Long> c = new LinkedHashMap<>();
        for (Publication p : pubs) for (String m : p.getMotsCles()) c.merge(m.trim(), 1L, Long::sum);
        return c.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(n).map(Map.Entry::getKey).collect(Collectors.toList());
    }

    /** « INSTITUT SUPERIEUR D'INFORMATIQUE » → « Institut Superieur d'Informatique ». */
    static String titre(String s) {
        String[] petits = {"de", "des", "du", "d", "et", "la", "le", "les", "l", "a", "en"};
        StringBuilder sb = new StringBuilder();
        for (String w : s.toLowerCase(Locale.FRENCH).split(" ")) {
            if (w.isEmpty()) continue;
            String[] parts = w.split("'", 2);
            String base = parts[0];
            String r = Arrays.asList(petits).contains(base) && sb.length() > 0 ? base : Character.toUpperCase(base.charAt(0)) + base.substring(1);
            if (parts.length == 2 && !parts[1].isEmpty()) r = r + "'" + Character.toUpperCase(parts[1].charAt(0)) + parts[1].substring(1);
            sb.append(r).append(' ');
        }
        return sb.toString().trim().replace("Superieur", "Supérieur").replace("Ecole", "École").replace("Universite", "Université")
                .replace("Ingenieurs", "Ingénieurs").replace("Etudes", "Études").replace("Faculte", "Faculté").replace("Appliquees", "Appliquées")
                .replace("Mathematiques", "Mathématiques").replace("Generale", "Générale").replace("Technologique", "Technologique");
    }
}

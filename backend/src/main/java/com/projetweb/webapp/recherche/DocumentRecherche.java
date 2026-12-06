package com.projetweb.webapp.recherche;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Document du fonds documentaire (Partie 3, chapitre 24) : article, thèse, mémoire… téléversé depuis le back-office,
 * analysé localement (texte, résumé, mots-clés, axes) puis indexé après validation humaine.
 */
@Entity @Table(name = "documents_recherche")
@Getter @Setter @NoArgsConstructor
public class DocumentRecherche {

    public enum Type { ARTICLE_JOURNAL, CONFERENCE, CHAPITRE, THESE, MEMOIRE_MASTERE, RAPPORT, AUTRE }
    /** §23.2 : du plus restrictif au plus ouvert. */
    public enum Visibilite { PRIVE, INTERNE, PUBLIC_RESUME, PUBLIC }
    /** §24.3 */
    public enum Statut { DEPOSE, EN_TRAITEMENT, A_VERIFIER, PUBLIE, ECHEC, RETIRE }
    public enum OrigineResume { AUTEUR, EXTRACTIF, SAISI }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 600) private String titre;
    @Column(length = 3000) private String auteursTexte;
    private Integer annee;
    @Enumerated(EnumType.STRING) @Column(length = 30) private Type type = Type.AUTRE;
    @Column(length = 5) private String langue;
    @Column(length = 200) private String doi;
    @Column(length = 1000) private String venue;

    @Column(length = 12000) private String resume;
    @Enumerated(EnumType.STRING) @Column(length = 20) private OrigineResume origineResume;
    /** Résumé dans l'autre langue (abstract anglais d'une thèse française, par exemple). */
    @Column(length = 12000) private String resumeAutreLangue;
    @Column(length = 5) private String langueResumeAutre;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "document_mots_cles", joinColumns = @JoinColumn(name = "document_id"))
    @Column(name = "mot_cle", length = 200) @OrderColumn(name = "ordre")
    private List<String> motsCles = new ArrayList<>();

    /** Mots-clés de l'auteur trouvés dans le fichier (les autres viennent de l'extraction automatique). */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "document_mots_cles_auteur", joinColumns = @JoinColumn(name = "document_id"))
    @Column(name = "mot_cle", length = 200) @OrderColumn(name = "ordre")
    private List<String> motsClesAuteur = new ArrayList<>();

    /** Axes validés par l'administrateur. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "document_axes", joinColumns = @JoinColumn(name = "document_id"))
    @Column(name = "axe_id") @OrderColumn(name = "ordre")
    private List<Long> axeIds = new ArrayList<>();

    /** Axes proposés par le système avec leur score de confiance, au format « id:score;id:score ». */
    @Column(length = 500) private String axesProposes;

    /** Auteurs membres du laboratoire (liens vers les pages des chercheurs). */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "document_chercheurs", joinColumns = @JoinColumn(name = "document_id"))
    @Column(name = "chercheur_id") @OrderColumn(name = "ordre")
    private List<Long> chercheurIds = new ArrayList<>();

    @Enumerated(EnumType.STRING) @Column(length = 20) private Visibilite visibilite = Visibilite.PRIVE;
    private LocalDate embargoJusquau;
    private boolean attestationDroits;
    private Instant attestationLe;

    @Enumerated(EnumType.STRING) @Column(length = 20) private Statut statut = Statut.DEPOSE;
    @Column(length = 1000) private String messageErreur;

    // Rattachement (§24.2)
    private Long publicationId;
    private Long theseId;
    private Long masterId;

    // Fichier courant
    @Column(length = 255) private String nomFichier;
    @Column(length = 100) private String contentType;
    private long taille;
    @Column(length = 64) private String sha256;
    @JsonIgnore @Column(length = 500) private String cheminFichier;
    private int version = 1;
    private int nbPages;
    private int nbPassages;
    /** Densité moyenne de texte : sous le seuil, le document relève de l'OCR. */
    private int caracteresParPage;
    private boolean ocrNecessaire;
    @Column(length = 200) private String versionPipeline;
    @Column(length = 4000) private String tableMatieres;
    /** Indicateurs de confiance des métadonnées extraites (§25.7) : « titre:VERT;auteurs:ORANGE;… ». */
    @Column(length = 500) private String confiances;
    /** Métadonnées lues dans le fichier, comparées à la fiche rattachée (§25.3) : JSON. */
    @Column(length = 20000) private String metadonneesExtraites;

    private Long deposeParId;
    @Column(length = 200) private String deposePar;
    private Instant deposeLe = Instant.now();
    private Instant traiteLe;
    private Instant publieLe;
    private long consultations;
    private long telechargements;

    /** Visibilité effective : pendant l'embargo, le PDF n'est jamais diffusé (au plus « Public – résumé seul »). */
    public Visibilite visibiliteEffective() {
        if (statut != Statut.PUBLIE) return Visibilite.PRIVE;
        if (embargoJusquau != null && embargoJusquau.isAfter(LocalDate.now()) && visibilite == Visibilite.PUBLIC)
            return Visibilite.PUBLIC_RESUME;
        return visibilite;
    }
}

# LIMTIC — Plateforme web du laboratoire

Site web public, back-office, générateur du **rapport d'activité annuel** et **moteur de recherche documentaire local** du laboratoire **LIMTIC**
(Institut Supérieur d'Informatique, Université de Tunis El Manar), avec un module d'intelligence artificielle facultatif basé sur Google Gemini.

![Java 17](https://img.shields.io/badge/Java-17-orange) ![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F) ![Angular 21](https://img.shields.io/badge/Angular-21-DD0031) ![Gemini](https://img.shields.io/badge/IA-Google%20Gemini-4285F4) ![Lucene 9](https://img.shields.io/badge/Lucene-9.12-blue) ![Tests](https://img.shields.io/badge/tests-42%20r%C3%A9ussis-brightgreen) ![CI](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF)

## Démonstration

[![Démonstration de la plateforme LIMTIC](docs/demo.gif)](docs/demo.mp4)

▶️ **[Vidéo complète en MP4](docs/demo.mp4)** : nouveau design (barre latérale sombre, tableau de bord animé), site public et version mobile,
moteur de recherche local avec « Pourquoi ce résultat ? », réseau de collaborations, saisie d'une publication en 4 étapes,
projets, fonds documentaire et aperçu du rapport d'activité 2025 avec export Word / PDF.

<!-- Pour un lecteur vidéo intégré : sur GitHub, modifiez ce README, glissez docs/demo.mp4 dans l'éditeur
     et remplacez cette ligne par le lien https://github.com/user-attachments/... généré. -->

## Architecture

<p align="center"><img src="docs/architecture/architecture.svg" alt="Architecture de la plateforme LIMTIC (schéma animé)" width="100%"></p>

<p align="center"><img src="docs/architecture/pipeline-recherche.svg" alt="Pipeline du moteur de recherche local (schéma animé)" width="100%"></p>

Les deux schémas ci-dessus sont des SVG animés (flux en mouvement, apparition des étapes) ; ils s'affichent directement sur GitHub.
Le parcours d'une donnée jusqu'au rapport d'activité :

```mermaid
sequenceDiagram
    autonumber
    actor C as Chercheur
    actor A as Administrateur
    participant F as Site (Angular SSR)
    participant B as API Spring Boot
    participant R as Moteur local (Lucene + LSA)
    participant D as Base H2
    C->>F: Saisit une publication (formulaire en 4 étapes)
    F->>B: POST /api/forms/publications (JWT)
    B->>D: Brouillon → soumis
    A->>F: Valide la fiche
    F->>B: POST /api/forms/publications/{id}/valider
    B->>D: Publication validée
    Note over F,D: La publication apparaît aussitôt sur le site public
    A->>F: Dépose le PDF dans le fonds documentaire
    F->>B: POST /api/documents
    B-->>R: Extraction puis indexation (BM25 + vecteurs LSA)
    A->>F: Aperçu du rapport → « Générer le rapport »
    F->>B: POST /api/report/2025/generate
    B->>D: Calcule les champs du rapport (champs jaunes)
    B-->>F: Version v1 : Word + PDF + CSV
```

```mermaid
flowchart LR
    subgraph Public["Site public (sans connexion)"]
        ACC[Accueil] --> CH[Chercheurs] --> PC[Page chercheur]
        ACC --> PUB[Publications] & PRJ[Projets] & EVT[Événements]
        ACC --> RECH[Recherche locale] --> DOC[Fiche document]
        ACC --> COL[Réseau de collaborations]
    end
    subgraph BO["Espace connecté (rôles JWT)"]
        DASH[Tableau de bord] --> SAI[Saisie F1–F18] --> CTRL[Contrôles] --> APC[Aperçu + export]
        DASH --> FONDS[Fonds documentaire] --> VERIF[Vérification] --> IDX[(Index)]
        DASH --> ADM[Administration]
    end
    IDX -.-> RECH
    APC --> WORD[[Word / PDF / CSV]]
```

## Fonctionnalités

**Nouveau design (v4)**
- Charte LIMTIC : vert du logo et marine, barre latérale sombre avec le logo en blanc et l'illustration des bâtiments de l'ISI Ariana.
- Barre du haut avec recherche, cloche d'alertes et menu du compte ; groupes de menu repliables.
- Tableau de bord : compteurs animés, production par axe, actualités, éléments à traiter, chercheurs les plus actifs.
- Animations : apparition en cascade, transitions de page (View Transitions), compteurs, survols, schémas ; respect de « réduire les animations ».
- **Mobile** : barre de navigation en bas (Accueil, Publications, Projets, Fonds doc, Plus), menu latéral sombre, cartes, puces de filtre, accueil centré.
- Saisie d'une publication en **4 étapes** (Informations, Auteurs, Détails, Validation) avec aperçu en direct et taux de complétude.
- Projets : onglets Tous / En cours / Terminé / À venir, actions voir / modifier / supprimer, cartes sur mobile.
- Aperçu du rapport avec panneau **Options d'export** (Word ou PDF, « Générer le rapport », « Télécharger »).
- **Réseau de collaborations** (`/collaborations`) : graphe des co-publications entre chercheurs, calculé à partir des publications, coloré par équipe.
- Page de connexion avec panneau institutionnel, fiche document avec vignette PDF.

**Partie 1 — Site web public et back-office**
- Accueil, page du directeur, axes de recherche, annuaire des chercheurs (photo, ORCID, Google Scholar, ResearchGate, LinkedIn).
- Doctorants et mastériens, publications avec recherche, filtres, badges de classement (Scimago Q1–Q4, CORE A\*–C, facteur d'impact) et export BibTeX / CSV.
- Événements (à venir / archives) avec programme, intervenants et galerie photo ; page contact avec captcha.
- Back-office : chercheurs, publications (avec PDF), axes, événements, paramètres du site, messages, comptes et rôles, alertes.
- Comptes : JWT, rôles (directeur, administrateur, chercheur, modérateur, utilisateur), mot de passe oublié, désactivation.

**Partie 2 — Rapport d'activité annuel**
- Campagne annuelle, formulaires F1 à F18, circuit brouillon → soumis → validé, contrôles bloquants et avertissements.
- Récapitulatif calculé automatiquement, aperçu, génération **Word** et **PDF**, versions et journal d'audit.
- CIN chiffrés en base (AES-256-GCM), jamais exposés publiquement.

**Partie 3 — Fonds documentaire et moteur de recherche local**
- Dépôt de PDF / DOCX (glisser-déposer, lot de 20, barre de progression), analyse automatique : texte, nettoyage, langue, métadonnées, résumé, mots-clés, axes, découpage en passages.
- Écran de vérification : PDF à gauche, données extraites à droite avec indicateurs de confiance, publication en un clic.
- Recherche **lexicale** (Lucene BM25, français et anglais), **sémantique** (espace LSA calculé sur le fonds) et **hybride** (fusion RRF), lexique thématique bilingue.
- Page publique `/recherche` : facettes, extraits surlignés avec numéro de page, « Pourquoi ce résultat ? », suggestions, URL partageable ; fiches `/documents/:id`, `/thematiques`, recherche par l'exemple.
- **Tout tourne dans l'application** : aucune requête ne part vers un service externe (pas de Gemini, pas d'API tierce). Le site peut être hébergé tel quel.
- Niveaux de diffusion (privé, interne, résumé public, public), embargo, attestation de droits, journal des requêtes anonyme, statistiques et évaluation (P@5, R@10, MRR, nDCG@10).

**Module IA (Google Gemini, facultatif)**
- Assistant conversationnel, recherche sémantique (embeddings), recommandations, résumés et mots-clés, analyse des tendances.
- Sans clé Gemini, l'application fonctionne quand même : la recherche passe en mode lexical.

**Qualité**
- Intégration continue GitHub Actions (`.github/workflows/ci.yml`) : tests Maven, tests Vitest, build de production, build des images Docker.

## Captures d'écran

### Ordinateur

| Tableau de bord | Saisie d'une publication (4 étapes) |
|---|---|
| ![Tableau de bord](docs/captures/05-tableau-de-bord.png) | ![Saisie](docs/captures/06-saisie-publication.png) |
| **Aperçu du rapport et export** | **Projets** |
| ![Aperçu du rapport](docs/captures/07-rapport-apercu.png) | ![Projets](docs/captures/08-projets.png) |
| **Recherche locale (« Pourquoi ce résultat ? »)** | **Fiche d'un document** |
| ![Recherche](docs/captures/09-recherche.png) | ![Fiche document](docs/captures/10-fiche-document.png) |
| **Fonds documentaire** | **Vérification d'un document** |
| ![Fonds](docs/captures/11-fonds-documentaire.png) | ![Vérification](docs/captures/12-verification.png) |
| **Réseau de collaborations** | **Évaluation du moteur** |
| ![Collaborations](docs/captures/04-collaborations.png) | ![Évaluation](docs/captures/13-evaluation.png) |
| **Accueil du site public** | **Connexion** |
| ![Accueil](docs/captures/01-accueil.png) | ![Connexion](docs/captures/00-connexion.png) |
| **Publications** | **Page d'un chercheur** |
| ![Publications](docs/captures/02-publications.png) | ![Chercheur](docs/captures/03-profil-chercheur.png) |

### Mobile

| Accueil | Tableau de bord | Menu | Publications | Projets | Rapport |
|---|---|---|---|---|---|
| <img src="docs/captures/m1-accueil.png" width="150"> | <img src="docs/captures/m2-tableau-de-bord.png" width="150"> | <img src="docs/captures/m7-menu.png" width="150"> | <img src="docs/captures/m3-publications.png" width="150"> | <img src="docs/captures/m5-projets.png" width="150"> | <img src="docs/captures/m8-rapport.png" width="150"> |

## Technologies

| Couche | Outils |
|---|---|
| Backend | Java 17, Spring Boot 3.5 (Web, Security, Data JPA, Validation, Mail), JWT, H2 (ou PostgreSQL), Apache POI (Word), OpenPDF (PDF), jsoup |
| Recherche | Apache Lucene 9.12 (BM25, analyseurs français et anglais), Apache PDFBox 3 (extraction PDF), LSA maison (SVD randomisée), Tesseract facultatif (OCR) |
| Frontend | Angular 21 (composants autonomes, signals), TypeScript, SCSS, Vitest |
| IA | API Google Gemini (`generateContent`, embeddings) appelée uniquement depuis le backend |

## Structure du projet

| Dossier | Rôle |
|---|---|
| `backend/` | API REST Spring Boot : sécurité JWT, site public, back-office, rapport d'activité, module IA |
| `frontend/` | Application web Angular 21 (site public + espace connecté) |
| `backend/.../recherche/` | Partie 3 : dépôt, pipeline d'analyse, index Lucene, espace sémantique, API de recherche |
| `docs/` | Vidéo de démonstration, captures d'écran et schémas d'architecture animés (`docs/architecture/`) |
| `.github/workflows/` | Intégration continue (tests et builds) |

## Prérequis

- **Java 17** ou plus récent (Maven est fourni via `mvnw`)
- **Node.js 20.19+** (ou 22) et npm
- Facultatif : une clé Gemini gratuite sur https://aistudio.google.com/apikey

## Tests

| Partie | Commande | Résultat |
|---|---|---|
| Backend (JUnit 5 + MockMvc) | `cd backend && ./mvnw test` | **34 tests réussis** |
| Frontend (Vitest) | `cd frontend && npm test -- --watch=false` | **8 tests réussis** |

Ce que couvrent les tests backend :
- `WebappApplicationTests` (6) : démarrage, consultation publique, absence de CIN dans l'API, accès refusé sans jeton, connexion, recherche sans clé Gemini.
- `SitePublicTests` (5) : pages publiques sans CIN, filtres et export BibTeX/CSV, contact avec captcha, mot de passe oublié (lien à usage unique) et compte désactivé, contrôle du contenu réel des fichiers déposés.
- `RechercheTests` (10) : corpus indexé, recherche translingue (requête française, document anglais), suggestions de reformulation, confidentialité (privé / interne invisibles du public), embargo, parcours complet dépôt → analyse → publication → retrait, refus des faux PDF, seuils d'évaluation, thématiques et lexique, nettoyage du texte.
- `RapportActiviteTests` (13) : valeurs du rapport 2025 (annexe E), anomalies détectées, règle III-3 paramétrable, CIN invisibles pour un non-administrateur, versions provisoire et finale, liens de téléchargement signés, réouverture journalisée, workflow du chercheur, fiche individuelle sans CIN, import CSV.

```text
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0 -- in com.projetweb.webapp.RapportActiviteTests
[INFO] Tests run: 10, Failures: 0, Errors: 0, Skipped: 0 -- in com.projetweb.webapp.RechercheTests
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0 -- in com.projetweb.webapp.SitePublicTests
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0 -- in com.projetweb.webapp.WebappApplicationTests
[INFO] Tests run: 34, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

## Installation et lancement

### 1. Lancer le backend

```bash
cd backend
# Clé Gemini gratuite : https://aistudio.google.com/apikey  (ne jamais la mettre dans le code)
export GEMINI_API_KEY="votre_cle"          # Windows PowerShell : $env:GEMINI_API_KEY="votre_cle"
./mvnw spring-boot:run                      # Windows : mvnw.cmd spring-boot:run
```

L'API démarre sur http://localhost:8080. Par défaut la base est **H2** (fichier `backend/data/`), rien à installer.
Au premier démarrage, le jeu d'essai 2025 du LIMTIC (voir plus bas) et 5 comptes sont créés :

| Email | Rôle | Mot de passe |
|---|---|---|
| directeur@limtic.local | Directeur (super-admin), relié à Ezzeddine | `admin123` (ou `ADMIN_PASSWORD`) |
| admin@limtic.local | Administrateur | idem |
| chercheur@limtic.local | Chercheur, relié à  Walid | idem |
| moderateur@limtic.local | Modérateur | idem |
| user@limtic.local | Utilisateur | idem |

#### Variables d'environnement

| Variable | Défaut | Rôle |
|---|---|---|
| `GEMINI_API_KEY` | *(vide)* | Clé Google Gemini. Sans clé : l'assistant/résumés/mots-clés renvoient un message explicite et la recherche passe en mode lexical (TF-IDF). |
| `GEMINI_MODEL` | `gemini-2.5-flash` | Modèle de génération |
| `GEMINI_EMBEDDING_MODEL` | `gemini-embedding-001` | Modèle d'embeddings (recherche sémantique, recommandations) |
| `JWT_SECRET` | secret de dev | **À changer en production** (≥ 32 caractères) |
| `ADMIN_PASSWORD` | `admin123` | Mot de passe des comptes de démo |
| `CIN_ENCRYPTION_KEY` | *(dérivée de `JWT_SECRET`)* | Clé AES-256 (32 octets en Base64, `openssl rand -base64 32`) qui chiffre les CIN en base. **Obligatoire en production, à sauvegarder** : sans elle les CIN sont illisibles. |
| `RAPPORT_LIEN_MINUTES` | `10` | Durée de validité des liens signés de téléchargement du rapport |
| `SEED_DEMO_DATA` | `true` | `false` pour ne pas créer de données de démo |
| `CORS_ORIGINS` | `http://localhost:4200,http://localhost:4000` | Origines autorisées |
| `SPRING_PROFILES_ACTIVE=postgres` + `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | — | Utiliser PostgreSQL au lieu de H2 |
| `FRONT_URL` | `http://localhost:4200` | Adresse du site, utilisée dans le lien « mot de passe oublié » |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_STARTTLS` | *(vide)* | Serveur d'envoi des e-mails. Sans SMTP, le lien de réinitialisation est écrit dans les logs du backend. |
| `MAIL_FROM` | `no-reply@limtic.local` | Expéditeur des e-mails |
| `RATE_LIMIT_PER_MINUTE` | `10` | Requêtes POST par minute et par IP sur connexion, inscription, mot de passe oublié et contact (×6 pour la recherche et les PDF) |
| `APP_RECHERCHE_INDEXDIR` (`app.recherche.index-dir`) | `./data/index` | Dossier de l'index Lucene (reconstructible à tout moment depuis la base) |
| `APP_DOCUMENTS_DIR` (`app.documents.dir`) | `./data/documents` | Dossier des fichiers déposés (à sauvegarder avec la base) |

Tests : `./mvnw test`

### 2. Lancer le frontend

```bash
cd frontend
npm install
npm start            # http://localhost:4200
```

En développement, l'API est appelée sur `http://localhost:8080/api` (`src/environments/environment.ts`).
En production (`npm run build`), elle est appelée en **relatif** sur `/api` (`environment.prod.ts`) : front et API partagent le même nom de domaine.

### 3. Lancer avec Docker (recommandé pour l'hébergement)

Prérequis : Docker Desktop (Windows / macOS) ou Docker Engine + Compose (Linux).

```bash
cp .env.example .env          # Windows PowerShell : Copy-Item .env.example .env
# éditer .env : JWT_SECRET, ADMIN_PASSWORD, CIN_ENCRYPTION_KEY, FRONT_URL…
docker compose up -d --build  # premier build : quelques minutes
```

Le site est sur **http://localhost:4000** (connexion : `directeur@limtic.local` avec le mot de passe `ADMIN_PASSWORD` du fichier `.env`).

| Service | Image | Rôle |
|---|---|---|
| `backend` | `backend/Dockerfile` (Maven → JRE 17 + Tesseract pour l'OCR) | API Spring Boot, base H2, fichiers déposés et index de recherche dans le volume `limtic-data` (`/app/data`). Le port 8080 n'est pas publié. |
| `frontend` | `frontend/Dockerfile` (build Angular → Node 22) | Sert le site sur le port 4000 et relaie `/api` vers `backend:8080` |

Commandes utiles : `docker compose logs -f backend`, `docker compose down` (garde les données),
`docker compose down -v` (efface la base et les documents), sauvegarde du volume :
`docker run --rm -v limtic_limtic-data:/d -v ${PWD}:/b alpine tar czf /b/sauvegarde.tgz -C /d .`

En production, placer un reverse proxy HTTPS (nginx, Caddy, Traefik) devant le port 4000 et renseigner
`FRONT_URL=https://votre-domaine` et `NG_ALLOWED_HOSTS=votre-domaine` dans `.env`.

### 4. Héberger sans Docker

```bash
cd backend && ./mvnw -DskipTests package                      # → target/webapp-*.jar
JWT_SECRET=... CIN_ENCRYPTION_KEY=... ADMIN_PASSWORD=... FRONT_URL=https://limtic.exemple.tn \
  java -jar target/webapp-*.jar                                 # API sur :8080 (garder ce port privé)

cd frontend && npm ci && npm run build
PORT=4000 API_INTERNE=http://localhost:8080 NG_ALLOWED_HOSTS=limtic.exemple.tn \
  node dist/app-chercheurs/server/server.mjs                    # site sur :4000, relaie /api vers :8080
```

Le serveur Node sert le site et relaie `/api/*` vers Spring Boot ; il suffit de publier le port 4000 derrière HTTPS
(nginx, Caddy…). Un nginx peut aussi relayer `/api` directement vers :8080. Le moteur de recherche n'a besoin d'aucun
service externe : l'index est un dossier local, reconstruit au démarrage ou depuis « Pilotage du moteur ».
Pensez à sauvegarder `backend/data/` (base H2, documents déposés).

## Partie 3 — Fonds documentaire et moteur de recherche local (CDC LIMTIC v3.0, chapitres 22 à 31)

### Côté public
| Page | URL | Contenu |
|---|---|---|
| Recherche | `/recherche?q=…&mode=hybride|lexicale|semantique` | Autocomplétion, facettes (type, axe, année, langue) avec effectifs, extraits surlignés avec page, « Pourquoi ce résultat ? » (termes trouvés, synonymes du lexique, passage proche par le sens, rangs et scores), tri, pagination, suggestions si aucun résultat, URL partageable |
| Fiche document | `/documents/:id` | Résumé (et résumé dans l'autre langue), mots-clés, table des matières, PDF si autorisé, citation et BibTeX, documents similaires |
| Thématiques | `/thematiques` | Fonds par axe et nuage des thèmes du lexique, **recherche par l'exemple** (coller un paragraphe) |
| Projets | `/projets`, `/projets/:id` | Projets saisis dans le back-office (acronyme, description, financement, coordination, membres, partenaires) |
| Page chercheur | `/chercheurs/:id` | Lien « Documents dans le fonds » vers `/recherche?chercheur=…` |

La barre de recherche est aussi dans l'en-tête du site, sur l'accueil et dans la barre du haut du back-office.

### Côté back-office (menu « Fonds documentaire »)
| Écran | Rôle |
|---|---|
| Documents `/fonds` | Dépôt glisser-déposer avec progression, filtres, actions par lot (publier, retirer, retraiter, visibilité), export CSV. Un chercheur ne voit que ses dépôts |
| Vérification `/fonds/document/:id` | PDF à gauche ; à droite titre, auteurs, année, type, langue, DOI avec pastille de confiance (vert / orange / rouge), résumé (auteur, automatique ou saisi), mots-clés, axes proposés avec score, chercheurs liés, visibilité, embargo, attestation de droits ; journal du pipeline et versions du fichier |
| Lexique `/fonds/lexique` | Terme canonique, variantes (synonymes, traduction, sigles), axe ; import CSV |
| Pilotage `/fonds/moteur` | État de l'index et reconstruction, paramètres (poids des champs, seuil sémantique, fusion RRF ou pondérée…, modifiables par le directeur seul), statistiques d'usage, couverture, évaluation |
| Projets `/rapport/saisie/projets` | Saisie des projets (avec acronyme, axe, description, partenaires, site) : alimentent le rapport (F17) **et** le site public |

### Pipeline d'analyse d'un document
`EXTRACTION` (PDFBox, OCR Tesseract si installé et si le PDF est scanné, DOCX via POI) → `NETTOYAGE` (en-têtes et pieds répétés, numéros de page, césures) →
`LANGUE` → `METADONNEES` (les données de la fiche publication / thèse / mastère rattachée priment) → `RESUME` (résumé de l'auteur, sinon extractif) →
`MOTS_CLES` (mots-clés de l'auteur + TF-IDF n-grammes normalisés par le lexique) → `AXES` (similarité avec chaque axe) → `DECOUPAGE` (passages de 250 mots, 18 % de chevauchement, bibliographie isolée) → `ENREGISTREMENT`.
Chaque étape est journalisée (durée, message), réessayée 3 fois, et le document passe « À vérifier ». Rien n'est public avant validation humaine.

### Évaluation
34 requêtes de référence (`recherche/evaluation.json`, dont les 10 de l'annexe H), en français et en anglais, sur le corpus de démonstration :

| Mode | P@5 | R@10 | MRR | nDCG@10 |
|---|---|---|---|---|
| Lexicale | 0,51 | 0,99 | 0,97 | 0,966 |
| Sémantique | 0,52 | 0,98 | 1,00 | 0,986 |
| Hybride | 0,52 | 0,99 | 1,00 | 0,984 |

**À lire avec prudence** : le lexique thématique et les jugements de pertinence ont été construits sur ce même corpus de démonstration ;
ces chiffres servent de test de non-régression, pas de mesure de qualité sur de nouveaux documents. Le CDC (§31.2) demande
des jugements établis par deux annotateurs du laboratoire. (P@5 plafonne vers 0,5 parce que beaucoup de requêtes n'ont que 2 ou 3 documents pertinents.)

### Contenu de démonstration
Le corpus de 71 documents (`CorpusDemo`) est généré au premier démarrage à partir des 47 publications, 3 chapitres, 7 thèses et 14 mastères
du rapport 2025 : ce sont des **PDF de démonstration** (titre réel, résumé et mots-clés rédigés pour la démonstration), pas les articles originaux.
Les descriptions de projets et les biographies des chercheurs sont aussi des textes de démonstration générés à partir des données du rapport :
à remplacer par les textes du laboratoire depuis le back-office. Pour démarrer sans eux : `SEED_DEMO_DATA=false`.

### Champs du rapport d'activité alimentés par le site
Les champs surlignés en jaune du modèle de rapport (récapitulatif et tableaux) sont **calculés** à partir des données saisies dans le
back-office (chercheurs, doctorants, mastériens, publications, chapitres, thèses, mastères, manifestations, conventions, projets) :
voir la section « Module Rapport d'activité » plus bas. Une publication, une thèse ou un projet saisi une seule fois alimente à la fois le site public,
le moteur de recherche et le rapport.

## Module IA (Gemini)

Tous les appels Gemini passent par le backend (`/api/ia/*`) : la clé n'est jamais envoyée au navigateur.

| Fonction | Endpoint | Technique |
|---|---|---|
| Assistant conversationnel | `POST /api/ia/chat` | `generateContent` + catalogue des publications en contexte |
| Recherche sémantique | `POST /api/ia/search` | Embeddings Gemini + similarité cosinus (repli TF-IDF sans clé) |
| Recommandations | `GET /api/ia/recommend/{id}` | Embeddings + cosinus |
| Résumé | `POST /api/ia/summarize`, `/summarize/{id}` | `generateContent` |
| Mots-clés | `POST /api/ia/keywords` | `generateContent` avec sortie JSON structurée |
| Analyse des tendances | `POST /api/ia/trends` | Statistiques réelles + `generateContent` |
| État | `GET /api/ia/status` | — |

## Partie 1 — Site web public et back-office (CDC LIMTIC v1.0, chapitres 1 à 10)

### Pages publiques (sans connexion)
| Page | URL | Contenu |
|---|---|---|
| Accueil | `/` | Présentation, chiffres clés, dernières publications, agenda, axes |
| Le laboratoire | `/laboratoire` | Page du directeur (photo, mot du directeur, axes prioritaires) |
| Axes de recherche | `/axes`, `/axes/:id` | Description, responsables, membres, publications et projets de l'axe |
| Chercheurs | `/chercheurs`, `/chercheurs/:id` | Annuaire avec filtres ; profil avec photo, ORCID, Google Scholar, ResearchGate, LinkedIn, publications et encadrements |
| Doctorants / Mastériens | `/doctorants`, `/masteriens` | Sujet et encadrants (aucun CIN) |
| Publications | `/publications`, `/publications/:id` | Recherche plein texte, filtres type / année / auteur / axe / classement, tri, pagination, export **BibTeX** et **CSV** |
| Événements | `/evenements`, `/evenements/:id` | À venir / archives, statut calculé (à venir, en cours, terminé), programme, intervenants, galerie photo avec visionneuse |
| Contact | `/contact` | Coordonnées, carte, formulaire protégé par captcha arithmétique et champ piège anti-robot |

Classements affichés en badges : Scimago **Q1–Q4**, CORE **A\*, A, B, C**, facteur d'impact, SNIP.

### Back-office (administrateur)
- **Gestion publications** : type, venue, liste complète des auteurs, champs propres à chaque type (volume/numéro/pages, lieu/pays, éditeur/ISBN, institution…), classement et source, IF, SNIP, citations, dépôt du PDF.
- **Gestion chercheurs** : photo, bureau, téléphone, liens ORCID / Scholar / ResearchGate / LinkedIn, biographie ; export CSV des chercheurs, doctorants et mastériens (sans CIN).
- **Gestion des axes** : description et responsables.
- **Événements** : programme en texte riche ou PDF, intervenants, galerie photo (glisser-déposer pour l'ordre, légendes).
- **Paramètres du site** : identité, page du directeur, coordonnées, réseaux sociaux, référencement (SEO).
- **Messages de contact** : lecture, marquage lu / non lu, suppression.
- **Comptes & rôles** : activation / désactivation d'un compte (un compte désactivé ne peut plus se connecter).
- **Tableau de bord** : éléments à traiter (validations en attente, messages non lus, prochains événements, publications par type).
- Un chercheur relié à sa fiche modifie lui-même sa page publique (**Ma page chercheur**).
- Mot de passe oublié : lien à usage unique valable 30 minutes (jeton stocké haché).

### Sécurité des fichiers déposés
`POST /api/media` (connecté) accepte seulement JPEG, PNG, GIF, WebP et PDF, vérifiés sur le contenu réel du fichier (et non sur l'extension), 10 Mo par fichier. Les fichiers sont servis avec un en-tête `Content-Security-Policy: sandbox`. Le HTML riche (mot du directeur, programmes) est nettoyé côté serveur (jsoup).

### API publique
`GET /api/public/site | accueil | directeur | axes | axes/{id} | publications | publications/export?format=bibtex|csv | evenements | evenements/{id} | doctorants | masteriens | chercheurs/{id}/encadrements | captcha`, `POST /api/public/contact`, `POST /api/auth/forgot`, `POST /api/auth/reset`.

### Non inclus
- Version anglaise : les textes sont en français dans les composants, pas encore externalisés pour la traduction.
- Le module IA (assistant, résumés génératifs) appelle Google Gemini : il est facultatif et reste désactivé sans clé. Le moteur de recherche du site, lui, est entièrement local.
- Antivirus : un contrôle ClamAV des fichiers déposés est prévu (`app.clamav.host`, `app.clamav.port`), mais non activé par défaut.
- L'envoi réel des e-mails dépend de la configuration SMTP (variables ci-dessus).
- Les classements (Q1, A*…) sont à saisir pour chaque publication : les données de démonstration importées du rapport 2025 n'en contiennent pas.

## Module « Rapport d'activité annuel » (cahier des charges LIMTIC v3.0, chapitres 11 à 21)

Le module produit le rapport annuel du laboratoire (modèle ministériel) **calculé à partir des données saisies** :
aucun total n'est tapé à la main. Menu « Rapport d'activité » (directeur, administrateur, chercheur).

| Écran | Rôle |
|---|---|
| Campagne & récapitulatif | États Préparation → Saisie ouverte → Revue → Clôturée, récapitulatif calculé avec comparaison N-1, complétude par formulaire et par déclarant, paramètres de calcul |
| Saisie des formulaires | F3 à F17 (membres, doctorants, mastériens, publications, ouvrages, chapitres, brevets, obtentions végétales, habilitations, thèses, mastères, manifestations, conventions, projets). Cycle brouillon → soumis → validé, rejet avec motif obligatoire |
| Identification, Résumé, Situation financière | F1, F2 (3 × 500 caractères, propositions calculées), F18 (reliquat et total calculés) |
| Contrôles | Contrôles bloquants (CIN manquant, champs obligatoires, enregistrements non validés…) et avertissements (bilan textuel ≠ récapitulatif, auteur répété, indexation ≠ table…) avec lien « Corriger » |
| Aperçu | Rendu complet du rapport à l'écran, CIN masqués |
| Rapports | Génération Word (.docx modifiable), PDF, un CSV par tableau et un ZIP. Version provisoire avec filigrane « PROVISOIRE – NON VALIDÉ » et annexe des contrôles ; version finale après clôture, à partir d'une copie figée et chiffrée des données. Versions numérotées, empreinte SHA-256, liens de téléchargement signés (10 min), historique des téléchargements |
| Paramètres | Tables de correspondance (grade → corps, indexation → impactée, type de convention → rubrique), gabarit JSON versionné, import CSV/Excel avec compte rendu ligne par ligne |
| Journal d'audit | Créations, validations, rejets, clôtures, réouvertures, consultations de CIN, générations |
| Mon activité | Espace du chercheur : déclarations et fiche d'activité individuelle (PDF/Word, sans CIN) |

### Protection des CIN

* Chiffrés en base (AES-256-GCM, clé `CIN_ENCRYPTION_KEY`), unicité vérifiée par empreinte HMAC.
* Jamais renvoyés par l'API publique ni affichés sur le site ; consultation unitaire réservée à l'administrateur et journalisée.
* La version du rapport **avec CIN** n'est générée et téléchargeable que par le directeur ; la version sans CIN par l'administrateur.

### Jeu d'essai 2025

`backend/src/main/resources/donnees-essai/2025/` reprend les données réelles du rapport 2025 du LIMTIC
(membres, doctorants, publications, thèses, conventions…) **avec des numéros de CIN fictifs (99xxxxxx)**.
Il contient volontairement deux anomalies pour montrer les contrôles : un membre sans CIN (contrôle bloquant)
et un bilan textuel qui annonce 46 publications alors que le calcul en trouve 47 (avertissement).
Rechargement : Paramètres → « Recharger le jeu d'essai 2025 ».

Valeurs vérifiées par les tests (`RapportActiviteTests`, critères de l'annexe E) : corps A 12, corps B 30,
doctorants 27, cadres 15, étudiants en mastère 15, publications impactées 47, chapitres 3, thèses 7, mastères 14,
manifestations 1, conventions 5.

### API principale

| Méthode | Endpoint | Rôle |
|---|---|---|
| GET/POST/PUT/DELETE | `/api/forms/{categorie}[/{id}]` | Formulaires F3 à F17 |
| POST | `/api/forms/{categorie}/{id}/soumettre` · `/valider` · `/rejeter` | Workflow |
| GET | `/api/forms/{categorie}/{id}/cin` | Consultation d'un CIN (admin, journalisée) |
| GET/POST | `/api/report/campaigns`, PATCH `/api/report/campaigns/{annee}/status` | Campagnes, clôture, réouverture |
| GET | `/api/report/{annee}/summary` · `/checks` · `/preview` | Récapitulatif, contrôles, aperçu |
| POST | `/api/report/{annee}/generate?final=&withCin=&includeSoumis=` | Génération d'une version |
| GET | `/api/report/{annee}/versions`, `/api/report/files/{id}/download?format=` | Versions, lien signé |
| GET | `/api/report/telechargement/{jeton}` | Téléchargement par lien signé |
| POST | `/api/import/{categorie}`, `/api/import/jeu-essai-2025` | Import CSV/Excel |
| GET | `/api/me/activity?year=&format=pdf|docx` | Fiche d'activité individuelle |

### Points ouverts (à confirmer par le laboratoire, §15.6)

* **Rubrique III-3 (coopération)** : par défaut elle compte conventions de coopération + projets (5 en 2025, comme le rapport). Règle modifiable dans les paramètres de la campagne (conventions seules : 0 ; conventions + projets internationaux : 2).
* **Publications « impactées » (II-1)** : la table par défaut ne qualifie que WOS d'impactée, d'où un avertissement sur 12 publications Scopus/autres comptées impactées dans le rapport 2025. Adapter la table si le laboratoire retient une autre règle.
* **Site web** : la valeur du rapport 2025 (`www.isi.rnu.tn`) est reprise, faute d'URL propre au LIMTIC.
* **Relances par e-mail (RA-17)** non implémentées : aucun serveur SMTP n'est configuré. Le suivi se fait par l'écran de complétude.

## Idées pour la suite

Déjà ajouté dans cette version : réseau de collaborations, intégration continue, saisie guidée en étapes, panneau d'export du rapport.
Pistes possibles, toutes réalisables sans service externe :
- **Assistant local (RAG)** : répondre à une question en citant les passages du fonds documentaire, à partir de l'index Lucene déjà découpé en passages, avec un petit modèle de langage exécuté sur le serveur (Ollama, llama.cpp).
- **Import automatique** des publications depuis ORCID, HAL ou DBLP (avec validation humaine avant publication).
- **Recommandations** pour chaque chercheur : documents proches de ses travaux, co-auteurs potentiels d'après l'espace sémantique.
- **Tableau de bord pluriannuel** dès que plusieurs années de données seront saisies (évolution des publications par axe, part des revues Q1/Q2).
- **Application installable (PWA)** et mode hors ligne pour la consultation sur mobile.
- **Base PostgreSQL** et sauvegarde automatique du volume pour la mise en production.

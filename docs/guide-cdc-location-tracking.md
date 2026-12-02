# Guide Vehnix — Location, tracking temps réel et administration

Documentation des modules ajoutés par la mise à jour CDC (cahier des charges) du 13 novembre 2026. Elle décrit le fonctionnement côté produit, les étapes standard à suivre, et les endpoints à appeler.

Base API : `http(s)://<hôte>/api/v1`
Authentification : en-tête `Authorization: Bearer <access_token>` sur toutes les routes `/api/v1/protected/**`.
Swagger : `/swagger-ui.html`

---

## 1. Ce qui a été ajouté

Trois applications métier nouvelles, plus des extensions sur les annonces, l’admin, l’auth et les documents RDC.

| Module | Rôle | Pour qui |
| --- | --- | --- |
| **Location** (`rental`) | Demander un véhicule, recevoir un devis et un lien de paiement, suivre le statut de réservation | Client + admin |
| **Tracking** | Publier et suivre la position GPS d’une voiture ou d’une moto en temps réel | Chauffeur / livreur + admin + client de la location |
| **Livraison pièces** (`delivery`) | Commander la livraison d’une pièce, assigner un livreur, tracker le colis | Acheteur + admin + livreur |
| **Admin CDC** | Modifier les annonces, marquer vendu / en négociation, activer / désactiver, assigner un chauffeur | Administrateur |
| **Documents RDC** | Répertoire aligné sur les papiers locaux (carte grise, vignette, etc.) | Tous |

Les modules existants (annonces voiture / moto / pièce, panier, garages, mécaniciens, abonnements, messages, notifications, paiements FlexPay) restent disponibles. Ils sont listés en section 10.

---

## 2. S’inscrire et activer son compte

L’inscription accepte **un e-mail ou un numéro de téléphone** (au moins l’un des deux). Mot de passe : 6 caractères minimum, confirmé.

### Étapes standard

1. **Créer le compte** — `POST /auth/register`

```json
{
  "firstName": "Amina",
  "lastName": "Kabila",
  "city": "Kinshasa",
  "email": "amina@example.com",
  "phone": "+243810000000",
  "password": "secret12",
  "confirmPassword": "secret12",
  "pseudo": "amina"
}
```

Le serveur envoie un OTP (6 chiffres, ~4 minutes). Si un e-mail est fourni, l’OTP part par mail. Sinon, il part par SMS.

2. **Valider le compte** — `POST /api/v1/public/otp/validate`

```json
{ "identifier": "amina@example.com", "code": "123456" }
```

`identifier` est l’e-mail **ou** le téléphone utilisé à l’inscription. Le compte passe `isValid = true`.

3. **Se connecter** — `POST /auth/login`

```json
{ "identifiant": "amina@example.com", "password": "secret12" }
```

Réponse : `token` (1 h) et `refresh_token` (24 h). Utiliser le token Bearer ensuite.

4. **Renvoyer un OTP** si besoin — `POST /api/v1/public/otp/generate` avec `{ "identifier": "..." }`.
5. **Mot de passe oublié** — `PUT /api/v1/public/reset/password` (`identifier`, `code`, `newPassword`).
6. **Rafraîchir le token** — `POST /api/v1/protected/token/refresh` avec `{ "refreshToken": "..." }`.

Google OAuth : `GET /api/auth/google`.

---

## 3. Logiciel de location

Une location n’est pas un simple achat. Le flux sépare **l’annonce** (offre), **la demande** (besoin du client), **le devis** (admin), **le paiement** (lien / référence) et **le tracking** (chauffeur).

### 3.1 Publier une annonce de location

Créer une annonce voiture ou moto avec `listingType = RENT`. Au moins **un tarif** est obligatoire : jour, semaine ou mois.

- Voiture : `POST /api/v1/protected/cars/listings` (multipart : champ `listing` JSON + fichiers `images`)
- Moto : `POST /api/v1/protected/motos/listings`

Champs location :

| Champ | Usage |
| --- | --- |
| `rentPricePerDay` / `rentPricePerWeek` / `rentPricePerMonth` | Tarifs affichés |
| `withDriver` | Location avec chauffeur (le chauffeur peut être ajouté plus tard) |
| `driverUserId` | Utilisateur chauffeur, optionnel à la création |
| `rentalAvailable` | Le véhicule est encore disponible à la location |
| `transmission` | `MANUAL`, `AUTOMATIC`, `CVT`, `OTHER` |
| `year`, `mileageKm` | Facultatifs (CDC) |
| `latitude`, `longitude` | Position de l’annonce (les deux ensemble, ou aucun) |
| `documentIds` | Papiers RDC liés (voir section 8) |

Consulter le catalogue location :

- `GET /api/v1/public/cars/listings/type/RENT`
- `GET /api/v1/public/motos/listings/type/RENT`
- Filtres : `status=ACTIVE|NEGOTIATING|SOLD|RENTED`, `includeHistory=true` pour l’historique commercial

### 3.2 Étapes standard d’une réservation

```
1. Client choisit une annonce RENT
2. Client soumet une demande (dates, destinations, motif)
   → un fil de discussion support est ouvert automatiquement
3. Admin envoie le devis + lien de paiement (et peut assigner un chauffeur)
4. Client paie via le lien
5. Admin passe le statut à PAID ou CONFIRMED
   → l’annonce passe en RENTED
6. Le chauffeur publie les étapes GPS (Depart → En route → … → Fin)
7. Client / admin consultent le tracking lié à la demande
```

### 3.3 API demandes de location

| Action | Méthode | Route |
| --- | --- | --- |
| Soumettre une demande | `POST` | `/api/v1/protected/rentals` |
| Mes demandes | `GET` | `/api/v1/protected/rentals/mine` |
| Détail | `GET` | `/api/v1/protected/rentals/{id}` |
| Lister (admin) | `GET` | `/api/v1/protected/rentals/admin/all?status=PENDING` |
| Devis / lien de paiement (admin) | `PUT` | `/api/v1/protected/rentals/admin/{id}/quote` |
| Changer le statut (admin) | `PATCH` | `/api/v1/protected/rentals/admin/{id}/status?status=PAID` |

**Création — corps JSON**

```json
{
  "vehicleType": "CAR",
  "vehicleListingId": 8,
  "startDate": "2026-12-10",
  "endDate": "2026-12-13",
  "durationUnit": "DAYS",
  "durationValue": 3,
  "destinations": "Gombe, Limete",
  "plannedRoute": "Boulevard du 30 Juin",
  "motive": "Déplacement professionnel",
  "additionalInfo": "Besoin d’un siège enfant"
}
```

`vehicleType` : `CAR` ou `MOTO`. `durationUnit` : `DAYS`, `WEEKS`, `MONTHS`. La date de fin doit être après la date de début. L’annonce doit être de type `RENT`.

Le chauffeur de l’annonce (`driverUserId`) est copié sur la demande s’il existe déjà. Sinon l’admin l’ajoute au devis.

**Devis admin**

```json
{
  "quotedAmount": "120",
  "devise": "USD",
  "paymentLink": "https://pay.vehnixauto.com/r/100",
  "paymentReference": "RENT-100",
  "driverUserId": 9,
  "status": "CONFIRMED"
}
```

### 3.4 Statuts d’une demande

| Statut | Signification | Effet |
| --- | --- | --- |
| `PENDING` | Demande reçue, en attente de devis | Fil support ouvert |
| `CONFIRMED` | Devis accepté / réservation confirmée | L’annonce passe `RENTED` |
| `PAID` | Paiement enregistré | L’annonce passe `RENTED` |
| `CANCELLED` | Annulée | L’annonce n’est pas marquée louée |

Le devis et le lien de paiement sont aussi visibles dans le fil de discussion (`supportThreadId`) pour que le client n’ait pas à quitter le chat.

---

## 4. Tracking : numérotation et types d’étapes

Chaque point GPS porte un **tag** (étape). Les cinq étapes standard, dans l’ordre d’un trajet :

| N° | Tag stocké | Alias acceptés | Quand l’utiliser |
| --- | --- | --- | --- |
| 1 | `Depart` | `DEPART`, `DÉPART` | Départ du point de prise en charge |
| 2 | `En route` | `EN_ROUTE`, `ENROUTE`, `EN-ROUTE` | Véhicule en circulation |
| 3 | `Pause` | `PAUSE` | Arrêt intermédiaire |
| 4 | `Arrive` | `ARRIVE`, `ARRIVÉ`, `ARRIVEE`, `ARRIVÉE` | Arrivée à destination |
| 5 | `Fin` | `FIN`, `END` | Fin de mission, tracking clos |

Sans tag, le serveur enregistre `Depart`. Un tag libre est conservé tel quel (pour une étape métier spécifique), mais les clients doivent prioriser les cinq étapes ci-dessus pour rester interopérables.

Champs d’un événement :

- `latitude` / `longitude` : ensemble, ou absents. Bornes GPS valides.
- `isActive` : `true` tant que le trajet est en cours (la « dernière position » admin ne lit que les événements actifs).
- `message` : libellé humain obligatoire (« Départ Gombe », « Pause Ndjili »).
- `rentalRequestId` : lie le point à une demande de location.
- `driverUserId` : chauffeur qui publie.

### 4.1 Publier une position

| Cible | Méthode | Route |
| --- | --- | --- |
| Générique | `POST` | `/api/v1/protected/tracking/events` |
| Voiture | `POST` | `/api/v1/protected/tracking/cars` |
| Moto | `POST` | `/api/v1/protected/tracking/motos` |

Exemple voiture :

```json
{
  "carId": 8,
  "latitude": -4.3276,
  "longitude": 15.3136,
  "tag": "Depart",
  "isActive": true,
  "message": "Départ Gombe"
}
```

Exemple générique lié à une location :

```json
{
  "vehicleType": "CAR",
  "vehicleId": 8,
  "latitude": -4.3276,
  "longitude": 15.3136,
  "tag": "En route",
  "isActive": true,
  "message": "Vers Limete",
  "rentalRequestId": 100,
  "driverUserId": 9
}
```

### 4.2 Consulter le tracking

| Action | Méthode | Route |
| --- | --- | --- |
| Historique d’un véhicule (admin) | `GET` | `/api/v1/protected/tracking/admin/{vehicleType}/{vehicleId}` |
| Dernière position active (admin) | `GET` | `/api/v1/protected/tracking/admin/{vehicleType}/{vehicleId}/latest` |
| Historique d’une demande de location | `GET` | `/api/v1/protected/tracking/rental/{rentalRequestId}` |

`vehicleType` : `CAR` ou `MOTO`.

### 4.3 Temps réel (WebSocket)

Deux endpoints SockJS / STOMP, ouverts sans JWT (le filtre les autorise) :

- `/websocket`
- `/websocket/tracking`

Abonnements :

| Sujet | Contenu |
| --- | --- |
| `/topic/tracking/vehicle/car/{id}` | Positions voiture |
| `/topic/tracking/vehicle/moto/{id}` | Positions moto |
| `/topic/tracking/delivery/{id}` | Positions d’une livraison de pièce |

Chaque `POST` tracking publie immédiatement sur le topic correspondant. Côté client : connecter STOMP, s’abonner, afficher le dernier point sur la carte.

Kafka est **optionnel**. L’activer avec `KAFKA_ENABLED=true` et `KAFKA_BOOTSTRAP_SERVERS=...`. Topic : `vehnix.tracking.vehicle`, groupe `vehnix-tracking`. Désactivé par défaut.

---

## 5. Livraison des pièces

Même logique d’étapes GPS (`Depart` → `En route` → …), appliquée à un colis.

### Étapes standard

1. Acheteur crée la demande (`deliveryAddress` obligatoire, GPS optionnel).
2. Admin assigne un livreur (`courierUserId`). Statut `ASSIGNED`.
3. Le livreur publie un premier point tracking. Statut passe automatiquement à `IN_TRANSIT`.
4. Le livreur enchaîne les tags jusqu’à `Arrive` / `Fin`.
5. Admin clôture en `DELIVERED` (ou `CANCELLED`).

| Action | Méthode | Route |
| --- | --- | --- |
| Créer | `POST` | `/api/v1/protected/deliveries/parts` |
| Mes livraisons | `GET` | `/api/v1/protected/deliveries/parts/mine` |
| Détail | `GET` | `/api/v1/protected/deliveries/parts/{id}` |
| Lister (admin) | `GET` | `/api/v1/protected/deliveries/parts/admin/all?status=PENDING` |
| Assigner un livreur | `PATCH` | `/api/v1/protected/deliveries/parts/admin/{id}/assign` |
| Statut | `PATCH` | `/api/v1/protected/deliveries/parts/admin/{id}/status?status=DELIVERED` |
| Publier une position | `POST` | `/api/v1/protected/deliveries/parts/{id}/tracking` |
| Historique GPS | `GET` | `/api/v1/protected/deliveries/parts/{id}/tracking` |

Statuts : `PENDING` → `ASSIGNED` → `IN_TRANSIT` → `DELIVERED` (`CANCELLED` à tout moment).

Création :

```json
{
  "partListingId": 50,
  "deliveryAddress": "12 Avenue Kasa-Vubu",
  "city": "Kinshasa",
  "latitude": -4.3276,
  "longitude": 15.3136,
  "notes": "Appeler à l’arrivée",
  "paymentReference": "PAY-50"
}
```

Si `partListingId` est fourni, le vendeur de l’annonce est copié sur la livraison.

---

## 6. Fonctions administratives

Toutes les routes ci-dessous exigent un compte admin (`/api/v1/protected/admin/...`).

### 6.1 Comptes et activations utilisateur

| Action | Route |
| --- | --- |
| Changer le rôle | `PUT /users/{userId}/role` `{ "accountId": 2 }` |
| Verrouiller / déverrouiller | `PUT /users/{userId}/lock` `{ "locked": true }` |
| Types de comptes | `GET /accounts/type` |
| Créer un type de compte | `POST /accounts/type` |
| Créer un rôle | `POST /accounts` |
| Certifier un utilisateur | `PUT /api/v1/protected/certification/{userId}` `{ "state": true }` |
| Restaurer un compte | `PUT /api/v1/protected/recovery/user/{id}` |

### 6.2 Annonces : activer, désactiver, bannir

Valable pour voitures, motos et pièces (`cars` / `motos` / `parts`).

| Action | Suffixe |
| --- | --- |
| Lister (y compris inactives) | `GET /{ressource}/listings?status=ACTIVE` |
| Détail + nombre de signalements | `GET /{ressource}/listings/{id}` |
| Modifier | `PUT /{ressource}/listings/{id}` |
| Désactiver | `PATCH /{ressource}/listings/{id}/deactivate` |
| Réactiver | `PATCH /{ressource}/listings/{id}/activate` |
| Bannir | `PATCH /{ressource}/listings/{id}/ban` |
| Lever le ban (réactive) | `PATCH /{ressource}/listings/{id}/unban` |

Un signalement public (`POST /api/v1/protected/listing-reports`) désactive automatiquement l’annonce au **3ᵉ** rapport distinct.

### 6.3 Vendu, négociation, chauffeur

Ajouts CDC :

| Action | Route |
| --- | --- |
| Marquer vendu (historique conservé) | `PATCH .../cars/listings/{id}/sold` (idem motos) |
| Marquer en négociation / réservation | `PATCH .../cars/listings/{id}/negotiating` |
| Assigner un chauffeur (location seulement) | `PATCH .../cars/listings/{id}/driver` |
| Modifier un modèle | `PUT .../cars/models/{id}` |

Assignation chauffeur :

```json
{ "driverUserId": 9, "withDriver": true }
```

`driverUserId` à `null` laisse `withDriver` tel quel : on peut publier « avec chauffeur » et compléter l’identité plus tard. Un chauffeur ne s’applique **pas** à une annonce de vente.

Les statuts `NEGOTIATING`, `SOLD` et `RENTED` restent visibles publiquement (historique commercial). `INACTIVE` et `BANNED` sont masqués.

---

## 7. Notifications

| Action | Route |
| --- | --- |
| Créer une notification système | `POST /api/v1/protected/notifications` `{ "title", "description" }` |
| Notifications d’un utilisateur | `GET /api/v1/protected/notifications/user/{userId}` |
| Désactiver une notification | `PATCH /api/v1/protected/notifications/{id}/disable` |

Tags métier (`TagType`) : `FINANCES`, `SECURITY`, `PROMOTIONS`, `DEMANDES`, `SYSTEMS`, `LISTING`, `PART`, `PART_INQUIRY`, `EXCHANGE`, `AGENDA`, `SESSION`, `CERTIFICATION`, `SUBSCRIPTION`, `SUBSCRIPTION_CANCEL`.

Le courtier WebSocket `/topic/notifications` et `/user/queue/notifications` est prévu dans `NotificationDispatchService` mais **n’est pas encore branché** (envoi commenté). Les notifications persistées (liste + désactivation) fonctionnent. Pour le temps réel, utiliser aujourd’hui les topics tracking ci-dessus.

---

## 8. Documents RDC et numéros

Le répertoire public : `GET /api/v1/public/cars/documents`.

Documents conservés / ajoutés :

- Contrôle technique
- Vignette
- Assurance
- Procès-verbal de vente
- Carte grise

Retirés (non adaptés au contexte RDC) : quittance fiscale, document de gage / non-gage, certificat de propriété, certificat VIN, dédouanement, taxe routière, facture d’achat.

Sur une annonce, lier les papiers via `documentIds`. Les champs `plateNumber` (immatriculation) et `numberVin` restent optionnels.

Photos : jusqu’à **25 Mo par fichier**, 100 Mo par requête. Compression recommandée côté client.

---

## 9. Géolocalisation des annonces

Les coordonnées (`latitude`, `longitude`) peuvent être posées sur :

- annonces voiture / moto / pièce
- garages et mécaniciens
- demandes de livraison
- événements de tracking

Règle unique : les deux valeurs ensemble, ou aucune. Latitude ∈ [-90, 90], longitude ∈ [-180, 180]. Pays par défaut : `Democratic Republic of the Congo`.

---

## 10. Services disponibles (catalogue)

Préfixe : `/api/v1`. `public` = sans token, `protected` = JWT.

| Application | Public | Protégé | Notes |
| --- | --- | --- | --- |
| Auth | `/auth/register`, `/auth/login`, OTP, reset | refresh, mot de passe, certification | E-mail **ou** téléphone |
| Annonces voiture | `/public/cars/listings`, `/public/cars/models`, `/public/cars/documents` | CRUD + images | Types `SALE`, `RENT`, `EXCHANGE` |
| Annonces moto | `/public/motos/listings`, `/public/motos/models` | CRUD + images | Idem location |
| Pièces | `/public/parts/listings` | CRUD, images | Panier + livraison |
| Location | — | `/protected/rentals` | Nouveau CDC |
| Tracking | WebSocket `/websocket/tracking` | `/protected/tracking` | Nouveau CDC |
| Livraison pièces | — | `/protected/deliveries/parts` | Nouveau CDC |
| Admin | — | `/protected/admin` | Activation, ban, chauffeur, vendu |
| Notifications | — | `/protected/notifications` | Liste + désactivation |
| Messages | — | threads voiture / moto / pièce / support | Ouverts auto à la demande de location |
| Panier | — | `/protected/cart` | Achats pièces |
| Favoris | — | `/protected/favorites` | |
| Signalements | — | `/protected/listing-reports` | Seuil 3 → désactivation |
| Garages | lecture premium | `/protected/garages` | Photos |
| Mécaniciens | — | `/protected/mechanics` | Contacts de nuit pour premium |
| Abonnements | plans | `/protected/subscriptions` | FlexPay |
| Paiements | callback public | achats + abonnements | FlexPay |
| Glossaire pièces | lecture | admin + fichiers | |
| Catalogue devises | `/public` type card | — | |

---

## 11. Parcours type (check-list opérationnelle)

**Client location**

1. Inscription → OTP → login.
2. Parcourir `GET .../cars/listings/type/RENT`.
3. `POST /protected/rentals`.
4. Suivre le chat (`supportThreadId`) pour le devis et le lien de paiement.
5. Après paiement, s’abonner à `/topic/tracking/vehicle/car/{id}` et/ou `GET .../tracking/rental/{id}`.

**Admin location**

1. `GET /protected/rentals/admin/all?status=PENDING`.
2. Assigner un chauffeur si besoin : `PATCH .../admin/cars/listings/{id}/driver`.
3. `PUT .../rentals/admin/{id}/quote` (montant + lien).
4. `PATCH .../rentals/admin/{id}/status?status=PAID`.
5. Surveiller `GET .../tracking/admin/CAR/{id}/latest`.

**Chauffeur / livreur**

1. Publier `Depart` au chargement.
2. Publier `En route` à chaque tick GPS (carte).
3. `Pause` si arrêt.
4. `Arrive` à destination.
5. `Fin` pour clôturer (`isActive: false` recommandé).

**Acheteur de pièce**

1. Panier + paiement.
2. `POST /protected/deliveries/parts`.
3. Suivre `/topic/tracking/delivery/{id}`.

---

## 12. Vérification fonctionnelle

Couverture automatique : `CdcRentalTrackingDeliveryTest` (demandes de location, devis, passage `RENTED`, tags de tracking, GPS invalide, livraison, assignation chauffeur, visibilité `NEGOTIATING` / `SOLD` / `RENTED`).

Points d’attention connus :

- Les nouveaux contrôleurs sont actifs sur le profil `dev` (profil par défaut de l’application).
- Kafka est off par défaut ; le temps réel passe par WebSocket même sans Kafka.
- Push notification WebSocket utilisateur non branché (section 7).
- Table `listing_audit_logs` créée pour un journal admin ; pas encore d’API de lecture.

Swagger reste la référence interactive des schémas : `/swagger-ui.html`.

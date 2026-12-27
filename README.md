# Gmail Multi-Account Dashboard

Application web React + Spring Boot pour connecter plusieurs boites Gmail avec Google OAuth 2.0, lire Inbox + Spam par compte, et consulter une vue globale. Aucun mot de passe Gmail n'est demande ou stocke: l'ajout d'une boite passe par un lien OAuth Google.

## Architecture

```text
backend/
  src/main/java/com/glag/gmaildashboard/
    config/        AppProperties, CORS, configuration Spring
    controller/    GoogleOAuthController, GmailAccountController, GmailController
    dto/           Requetes/reponses API
    entity/        gmail_accounts, oauth_states, gmail_message_cache
    repository/    Repositories Spring Data JPA
    service/       OAuth Google, Gmail API, chiffrement AES-GCM
    security/      SecurityConfig
frontend/
  src/
    api.js         Client HTTP
    main.jsx       Interface React
    styles.css     Design responsive
```

## Flow OAuth

1. L'utilisateur entre une adresse Gmail dans l'app.
2. Le frontend appelle `POST /api/google/generate-link`.
3. Le backend cree un `state` securise dans `oauth_states` avec `requested_email`.
4. Le backend retourne une URL Google OAuth contenant `login_hint=email`.
5. L'utilisateur ouvre le lien et autorise l'app.
6. Google appelle `GET /api/google/callback?code=...&state=...`.
7. Le backend verifie que le state existe et n'est pas utilise.
8. Le backend echange le code contre les tokens, recupere l'email reel chez Google, chiffre le refresh token et sauvegarde le compte.
9. Le frontend n'a jamais acces aux tokens.

L'email tape au depart sert seulement de `login_hint`. La source de verite est l'email retourne par Google apres autorisation.

## Endpoints

- `POST /api/google/generate-link`
- `GET /api/google/callback?code=...&state=...`
- `GET /api/accounts`
- `DELETE /api/accounts/{id}`
- `GET /api/gmail/{accountId}/messages?label=INBOX`
- `GET /api/gmail/{accountId}/messages?label=SPAM`
- `GET /api/gmail/{accountId}/messages/{messageId}?label=INBOX`
- `GET /api/gmail/all/inbox`
- `GET /api/gmail/all/spam`

Example `POST /api/google/generate-link`:

```json
{
  "email": "compte@gmail.com"
}
```

Response:

```json
{
  "state": "random-secure-state",
  "requestedEmail": "compte@gmail.com",
  "url": "https://accounts.google.com/o/oauth2/v2/auth?..."
}
```

## Backend local

Prerquis: Java 17+, Maven 3.9+.

Pour tester gratuitement en local sans PostgreSQL, utilisez le profil H2:

```powershell
cd backend
$env:SPRING_PROFILES_ACTIVE="dev"
$env:GOOGLE_CLIENT_ID="xxxx.apps.googleusercontent.com"
$env:GOOGLE_CLIENT_SECRET="GOCSPX-..."
$env:GOOGLE_REDIRECT_URI="http://localhost:8080/api/google/callback"
$env:TOKEN_ENCRYPTION_SECRET="une-cle-longue-de-32-caracteres-minimum"
$env:FRONTEND_URL="http://localhost:5173"
mvn spring-boot:run
```

Par defaut le backend ecoute seulement sur `127.0.0.1`: seul votre ordinateur peut lire les emails.

Le dashboard affiche les 15, 30 ou 50 derniers emails recus par boite (Inbox + Spam) avec l'IP d'envoi, le domaine de l'expediteur et les resultats SPF, DKIM et DMARC calcules par Gmail.

Il se met a jour tout seul toutes les 10 secondes tant que la page est visible.

## PostgreSQL Neon

En production, le backend utilise PostgreSQL. Creez une base Neon Free, puis configurez:

```powershell
$env:DATABASE_URL="jdbc:postgresql://HOST.neon.tech/DB?sslmode=require"
$env:DATABASE_USERNAME="USER"
$env:DATABASE_PASSWORD="PASSWORD"
```

`application.properties` attendu:

```properties
server.port=${PORT:8080}
spring.datasource.url=${DATABASE_URL}
spring.datasource.username=${DATABASE_USERNAME}
spring.datasource.password=${DATABASE_PASSWORD}
spring.datasource.driver-class-name=org.postgresql.Driver
spring.jpa.hibernate.ddl-auto=update
spring.jpa.show-sql=false
spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect
app.frontend-url=${FRONTEND_URL}
app.google.client-id=${GOOGLE_CLIENT_ID}
app.google.client-secret=${GOOGLE_CLIENT_SECRET}
app.google.redirect-uri=${GOOGLE_REDIRECT_URI}
app.token-encryption-secret=${TOKEN_ENCRYPTION_SECRET}
```

## Google Cloud OAuth

1. Creez un projet Google Cloud.
2. Activez `Gmail API`.
3. Configurez l'ecran de consentement OAuth en mode `Testing`.
4. Ajoutez les scopes:
   - `https://www.googleapis.com/auth/gmail.readonly`
   - `https://www.googleapis.com/auth/userinfo.email`
   - `openid`
5. Creez un OAuth Client ID de type `Web application`.
6. Ajoutez les redirect URI:
   - local: `http://localhost:8080/api/google/callback`
   - production: `https://mon-backend-render.onrender.com/api/google/callback`
7. En mode Testing, ajoutez chaque adresse Gmail dans `Test users`.

## Frontend local

Prerquis: Node.js 20+.

```powershell
cd frontend
npm install
$env:VITE_API_URL="http://localhost:8080"
npm run dev
```

Ouvrez `http://localhost:5173`.

## Deploiement gratuit

Le `Dockerfile` a la racine construit une seule image (frontend + API). En ligne, l'app refuse de demarrer sans `APP_PASSWORD` (12 caracteres minimum) et `TOKEN_ENCRYPTION_SECRET`. Login: `admin` (ou `APP_USERNAME`) + `APP_PASSWORD`. Sur Render, `render.yaml` prepare tout et l'URL publique est detectee toute seule. Ailleurs, mettez-la dans `FRONTEND_URL` et `GOOGLE_REDIRECT_URI` (`.../api/google/callback`). Utilisez cette image unique: le login ne fonctionne pas si le frontend est heberge sur un autre domaine.

Variables:

```text
APP_PASSWORD=...
TOKEN_ENCRYPTION_SECRET=une-cle-longue-de-32-caracteres-minimum
GOOGLE_CLIENT_ID=...
GOOGLE_CLIENT_SECRET=...
GOOGLE_REDIRECT_URI=https://MON-APP/api/google/callback
FRONTEND_URL=https://MON-APP
DATABASE_URL=jdbc:postgresql://HOST:5432/DB
DATABASE_USERNAME=...
DATABASE_PASSWORD=...
```

## Securite

- Ne stockez jamais le mot de passe Gmail.
- Ne demandez jamais d'App Password.
- Ne renvoyez jamais `access_token` ou `refresh_token` au frontend.
- Le refresh token est chiffre avec AES-GCM via `TOKEN_ENCRYPTION_SECRET`.
- Gardez `GOOGLE_CLIENT_SECRET`, `TOKEN_ENCRYPTION_SECRET` et les identifiants Neon dans les variables d'environnement.

## Verification

```powershell
cd frontend
npm run build

cd ../backend
mvn -DskipTests compile
```

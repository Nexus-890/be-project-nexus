# Buyer Shop — local services and persistent data

Shop data is stored in the owning backend PostgreSQL databases. Restarting the
application or Docker containers preserves that data through named volumes.

## Start local services

Configure `infra/local-dev/.env`, then start infrastructure from `be-project-nexus`:

```powershell
docker compose --env-file infra/local-dev/.env -f infra/local-dev/compose.yaml up -d
.\lib\mvnw.cmd -f lib/pom.xml install
```

Start Config Server, Discovery, the required business services and the gateway
from their IDE run configurations or each module's `mvnw.cmd spring-boot:run`.
Wait for each service's Flyway migrations and health before using its API.
The frontend reads public catalog and auction data through gateway port 8080.

Provision credentials and service accounts with the
[Keycloak setup guide](../infra/local-dev/keycloak/README.md). Create products,
stock, carts and orders through the owning APIs; a database row alone does not
complete checkout, payment or shipping workflows.

## Images and persistence

Seller image uploads go through the backend with `SUPABASE_URL`,
`SUPABASE_SERVICE_KEY` and `SUPABASE_BUCKET` configured outside Git. Public image
URLs can be rendered by the frontend without exposing the service key.

Keep each service's data and Flyway history intact. Stopping a container does not
require reseeding or changing applied migration checksums.

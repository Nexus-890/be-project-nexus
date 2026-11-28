# Nexus Keycloak realm

## Run locally

From `be-project-nexus/infra/local-dev`, copy `.env.example` to `.env` if needed
and fill `DB_*`, `KEYCLOAK_PORT`, `KEYCLOAK_ADMIN` and
`KEYCLOAK_ADMIN_PASSWORD`. Keep credentials in the local environment.

```powershell
docker compose up -d postgres mailpit auth-service
```

Open `http://localhost:18080/admin` (or the configured `KEYCLOAK_PORT`). The
bootstrap administrator belongs to `master`; select `nexus` for application
configuration. Compose imports `realm-nexus.json` into a new realm and mounts
the Nexus login theme read-only. An existing realm is retained: restarting
Keycloak does not reapply its JSON or reset any account.

On an existing PostgreSQL volume, `auth_db` must already exist. Restarting
PostgreSQL does not rerun `init.sql`. Follow the root README database setup;
do not reset the shared volume to change realm configuration.

## Application accounts and browser access

The realm imports these identities without credentials. Set a non-temporary
password for each needed account through **Users → account → Credentials** in
the Admin Console. Preserve their UUIDs and assigned roles.

| Account | UUID | Realm role |
| --- | --- | --- |
| `admin@nexus.local` | `68000000-0000-4000-8000-000000000001` | `ADMIN` |
| `seller@nexus.local` | `68000000-0000-4000-8000-000000000002` | `SELLER` |
| `buyer@nexus.local` | `68000000-0000-4000-8000-000000000003` | `BUYER` |

The import defines the four fixed application realm roles and their composite
`nexus-web` client privileges. `SUPPORT_STAFF` has no imported account. For an
existing realm, apply reviewed client-role and composite-role changes through
the Admin Console/API; importing source again does not update the realm.

`nexus-web` is public and uses Authorization Code with mandatory PKCE `S256`.
Its local redirects are `http://localhost:3000/*` and its browser origin is
`http://localhost:3000`. Implicit flow and password/direct grants are disabled;
there is no browser client secret. RS256 access tokens contain the user's
unchanged UUID in `sub`, flat `roles` and `privileges` arrays, and the
`nexus-services` audience. Keep the `basic` client scope so tokens include `sub`.

## Confidential service clients

Create the following OpenID Connect clients in **Clients**, enable client
authentication and service accounts, and disable standard and implicit flows.
Disable direct access grants except for `user-service`, whose current-password
check uses that grant. Copy each private client secret into the corresponding
service environment variable. Keep secrets out of committed JSON and logs.

| Client | Service-account roles from `realm-management` | Secret variable |
| --- | --- | --- |
| `user-service` | `manage-users`, `view-users`, `query-users`, `view-realm`, `query-clients`, `view-clients` | `KEYCLOAK_USER_SERVICE_CLIENT_SECRET` |
| `notification-service` | `view-users` | `KEYCLOAK_NOTIFICATION_SERVICE_CLIENT_SECRET` |
| `config-service` | `view-realm` | `KEYCLOAK_CONFIG_SERVICE_CLIENT_SECRET` |

Assign these roles on the client's **Service account roles** tab. The
notification client is needed when email delivery is enabled. The config client
is needed to read the four `KEYCLOAK_MANAGED` configuration values; an unavailable
or unreadable realm returns `503 CONFIG_IDENTITY_PROVIDER_UNAVAILABLE`.

Import these existing client JSON templates through **Clients → Import client**.
Their mappers and narrow scopes define machine identity without
`realm-management` privileges. Set the generated client secret in the named
consumer service, then restart that service after changing its environment.

| Template | Client | Consumer secret variable |
| --- | --- | --- |
| [auction-rating-client.json](auction-rating-client.json) | `nexus-auction-service` | `AUCTION_RATING_CLIENT_SECRET` |
| [catalog-rating-client.json](catalog-rating-client.json) | `nexus-catalog-service` | `CATALOG_RATING_CLIENT_SECRET` |
| [commerce-cost-client.json](commerce-cost-client.json) | `nexus-commerce-service` | `ORDER_CATALOG_COST_CLIENT_SECRET` |

The rating clients carry only `RATING.ELIGIBILITY.CHECK`; the commerce client
carries only `CATALOG.COST.READ`. All include the machine marker and
`nexus-services` audience. Commerce requires its cost-client credential for new
checkouts; a blank or mismatched value yields `COMMERCE_CATALOG_UNAVAILABLE`.
For a client that already exists, apply the template's settings and protocol
mappers to that client rather than creating a duplicate client ID.

## Realm policy, mail and existing deployments

For an existing realm, apply the corresponding values from `realm-nexus.json`
through **Realm settings**. The source import uses:

- Password policy `length(8) and passwordHistory(1) and regexPattern((?s).*\S.*)`.
- Five failed logins followed by a temporary 900-second lock; permanent lockout
  and quick-login throttling are disabled.
- Access-token lifetime and SSO idle timeout of 3600 seconds; SSO maximum of
  36000 seconds; refresh-token rotation enabled with zero reuse.
- Forgot password and email verification enabled. User reset links last 900
  seconds; administrator action links last 43200 seconds.
- User events retained for 2592000 seconds with `jboss-logging`; admin events
  retained without request bodies. The source JSON lists the enabled event types.

SMTP is configured from `KEYCLOAK_SMTP_HOST`, `KEYCLOAK_SMTP_PORT` and
`KEYCLOAK_SMTP_FROM` on a fresh import, using `NEXUS_SMTP_*` variables inside the
container. Local defaults are Mailpit at `mailpit:1025` with sender
`no-reply@nexus.local`, no authentication or TLS. Read mail at
`http://localhost:8025`. Apply matching mail settings in the Admin Console for
an existing realm.

The import does not modify existing identities, credentials, service clients or
role grants. Apply reviewed changes explicitly in a retained deployment and
sign in again after changing privileges. Keycloak and application profile
databases own separate data; see the
[administrative recovery guide](../../../docs/operations/admin-user-management.md)
for partial remote/local failures.

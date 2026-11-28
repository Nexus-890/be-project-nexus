# Admin users and system configuration — #211

Operational behavior for user administration, identity recovery and persistent
system configuration.

## User administration

All nine operations are in `docs/api/openapi/user-service.yaml`. ADMIN needs the
exact USER/ROLE privilege. SUPPORT_STAFF may update profile details, unlock,
and read roles/permissions; it cannot delete, set a password or replace roles,
including when a token happens to contain the corresponding privilege.
The gateway checks privileges and the service checks both privileges and roles.

Creation accepts registration fields plus nonempty `roleCodes`. The fixed set is
ADMIN, SUPPORT_STAFF, BUYER and SELLER. Roles and client-role permissions are read
from Keycloak; there is no role CRUD or revived local credentials/role database.
Email, phone and identity number use existing normalization/uniqueness behavior.
Profile updates accept fullName, dateOfBirth, gender, address and email only.

`USER_SOFT_DELETE=true` marks the profile DELETED with deletedAt and retains any
seller profile. With false, the service deletes the related seller profile and
flushes it before removing the user, within the same transaction. UserDeleted
audit remains independent of both profiles. An outbox or commit failure rolls
back both deletions and attempts to restore the original Keycloak state.
Both modes disable the Keycloak identity. Missing/already
deleted profiles return 404. Unlock checks Keycloak's brute-force detector,
clears it and restores a local LOCKED profile to ACTIVE; an unlocked target
returns 409. A disabled account is distinct from a brute-force lock.

UserRegistered, UserUpdated, UserDeleted, UserRoleAssigned, UserPasswordChanged
and UserUnlocked are written through common-outbox in the profile transaction
to `nexus.user.events`. Payloads retain actor/target/timestamp and the relevant
metadata, excluding credentials and full contact/profile snapshots. No-op
profile/role updates do not emit a false change event. The existing outbox relay
and notification event-log consumer perform delivery and deduplication.

Create compensates a failed role/profile/outbox/commit operation by removing its
new Keycloak identity. Update/delete/role replacement snapshot remote state and
restore it after SQL rollback, including transaction commit failures. Remote
compensation itself can fail; this is logged for reconciliation. Keycloak Admin
API and PostgreSQL do not participate in a shared transaction.

Password and brute-force counters have no restore operation in Keycloak. After
flushing profile/outbox, the service commits an independent journal intent before
the remote call. A successful response is recorded independently as
REMOTE_SUCCEEDED; COMPLETED commits together with the original profile/outbox.
SQL rollback therefore retains evidence of the remote result. A confirmed remote
success followed by local failure returns USER_IDENTITY_RECONCILIATION_REQUIRED
(503) with operationId. Do not repeat the password/unlock request on that error.
An uncertain response leaves PENDING; do not assume the remote operation failed.

The worker runs every 30 seconds (nexus.iam.reconciliation-interval in
milliseconds), including after restart. It processes only REMOTE_SUCCEEDED and
never repeats the remote call. It recreates the matching audit event and, for
unlock, restores LOCKED to ACTIVE only if the profile version is unchanged.
Audit, profile and COMPLETED commit together; repeated workers do not duplicate
the event. If the profile changed or disappeared, it records the confirmed remote
audit with profileReconciled=false and leaves REVIEW_REQUIRED for an operator.

The durable admin_identity_operations table belongs only to user_db; it stores
operation/actor/target identifiers, event type, profile version, state and times.
It never stores passwords or provider response bodies. Intent and confirmation
use brief, separate database connections built from the existing datasource
configuration, so they can commit even while the main profile pool is full.
Completion uses the main transaction connection. Allow capacity for these brief
journal connections in PostgreSQL. Check unresolved records:

```sql
SELECT operation_id, user_id, actor_id, event_type, profile_version, state,
       created_at, remote_confirmed_at
FROM admin_identity_operations
WHERE state <> 'COMPLETED'
ORDER BY created_at, operation_id;
```

For REMOTE_SUCCEEDED, restore local database/outbox availability and allow the
worker to retry; inspect its operationId log if it persists. PENDING may mean a
crash before sending, a rejected request, a lost response, or an applied remote
change whose confirmation could not commit. The responsible IAM operator must
correlate the operation time, actor and target with Keycloak admin audit and
confirm the outcome. Never infer a password from a hash or automatically resend
it. After positively confirming success, promote only that still-PENDING record
to REMOTE_SUCCEEDED with the verified remote_confirmed_at in a controlled local
transaction, then let the worker recreate audit/profile. If the outcome cannot
be established, retain the record for manual resolution. REVIEW_REQUIRED needs
an owner decision against the current profile; do not overwrite newer account
state or manufacture a second successful operation.

Recovery uses durable recording and reconciliation. Keycloak and PostgreSQL
do not participate in a distributed rollback.

The imported realm adds `passwordHistory(1)` to reject reusing the current
password. Existing realms must apply this policy through their normal Keycloak
configuration rollout; re-importing a file into an already-created realm does
not automatically update its policy. Password policy rejection returns
USER_IDENTITY_REJECTED (400), with no password material in events/log DTOs.

## System configuration

The two public operations are owned by config-service and documented in
`docs/api/openapi/config-service.yaml`. Gateway routes them to
`nexus.services.config-url` (default http://localhost:8888); Config Server is
needed before Eureka and does not require discovery registration.

GET lists all 57 SRS keys with typed value, historical SRS default,
description, owning service, applyMode and configuredValue, wrapped with complete-list page metadata.
Defaults from the old SRS are intentionally distinct from deployed values:
BUYER/SEPAY can differ from the historical USER/STRIPE defaults. Values fall
back to the SRS default when there is no Config Server source property.
The four realm settings SESSION_TIMEOUT_MINUTES, MAX_LOGIN_ATTEMPTS,
PASSWORD_POLICY and ACCESS_TOKEN_EXPIRY_MINUTES have applyMode KEYCLOAK_MANAGED:
value is read from the current realm (SSO idle timeout, brute-force failureFactor,
passwordPolicy and accessTokenLifespan). Seconds are converted to minutes without
integer truncation; MAX_LOGIN_ATTEMPTS is zero when brute-force protection is
disabled. configuredValue remains the source value; PUT rejects these keys with
CONFIG_KEY_EXTERNALLY_MANAGED. A missing credential, unavailable realm or invalid
realm response returns CONFIG_IDENTITY_PROVIDER_UNAVAILABLE (503), rather than
null or a fabricated default. Config Server startup does not contact Keycloak.
Provision the dedicated config-service account with view-realm through the Admin
Console and configure KEYCLOAK_CONFIG_SERVICE_CLIENT_SECRET; see the Keycloak README. Existing
realms need this provisioning too; realm import does not upgrade them.
The retry limit has applyMode RUNTIME; the remaining source settings have
applyMode CONFIG_SOURCE. This prevents a source-only change being reported as
an applied identity-provider policy.
Some SRS flags have no implemented business consumer; persisting such a source
setting does not introduce that business feature. Credentials and arbitrary
Spring property names are excluded from the registry.

PUT validates the actual JSON type and supported ranges. A string `"4"` is not an
integer and a string `"false"` is not a boolean. Unknown keys/types use owning
CONFIG_* Problem Details (400). It writes an overlay under the owning service;
the original versioned Config Server YAML files and applied migrations are kept.
Owner refresh uses the authenticated request's JWT with bounded connect/read
timeouts. Notification's retry properties are refreshed so the next decision
uses the new NOTIFICATION_RETRY_LIMIT without restart. Other settings retain
their consumer's refresh/restart behavior. Keycloak-managed settings require
the identity provider's configuration rollout, as described by their registry
metadata; writing a Spring property cannot update a Keycloak realm.

Overrides and pending audit envelopes share one atomic JSON snapshot at
`SYSTEM_CONFIG_STATE_FILE` (default `./data/system-configs.json`). Use a persistent
disk, one active Config Server per state file, and backups. An OS file lock
rejects a second writer. A staged intent is persisted before owner refresh;
restart recovers the desired source and the same audit eventId. Services still
holding pre-crash properties need their normal refresh/restart. A failed update
aborts its intent, restores the source and requests compensating owner refresh;
an unavailable owner can also prevent that compensation and is logged.

Set the same `CONFIG_AUDIT_SHARED_SECRET` (at least 32 characters, generated and
kept outside Git) in config-service and notification-service. The durable relay
signs the exact envelope bytes with HMAC-SHA256 and sends them to
`POST /internal/v1/system-config-audit`. This endpoint is absent from gateway
routes. Notification verifies the signature, event type and envelope metadata,
records it transactionally, and acknowledges only after persistence. Retries and
restart keep eventId; the existing event_logs uniqueness rule deduplicates them.
An unavailable recorder or missing secret retains the pending event for retry.
Config Server reads this secret from its process environment or JVM property;
it does not import the developer `.env` file. Configure the same secret for both
processes; setting it only in the notification `.env` is insufficient.
No new Kafka topic or cross-service SQL access is introduced.

## Identity journal migration

The identity operation journal is introduced by
`V9__admin_identity_operation_journal.sql`, after `V8__seller.sql`. Applied
migrations must retain their bytes and checksums.

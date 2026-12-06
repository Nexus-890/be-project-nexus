## Issue

Closes #

## What changed

-

## How it was tested

- [ ] `./mvnw verify` passes in every service I changed
- [ ] The service starts against its database (`ddl-auto: validate`)
- [ ] OpenAPI contracts and `docs/api/gateway-permissions.md` are updated for any new or changed endpoint

## Checklist

- [ ] Each acceptance criterion of the issue is met, or this description says why not
- [ ] No secret, `.env` file or IDE folder in the diff
- [ ] Applied Flyway migrations are unchanged; schema changes are in a new `V<n>__*.sql`

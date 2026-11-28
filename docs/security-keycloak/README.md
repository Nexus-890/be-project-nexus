# Keycloak token trust

Gateway and all nine business services trust Keycloak realm `nexus` with audience
`nexus-services`. Each resource server verifies the RS256 signature, issuer,
expiry and audience independently. Legacy user-service tokens are not trusted.
See [ADR-006](../adr/ADR-006-service-authentication-RS256.md).

`privileges` is a flat JSON array of exact authorities. The gateway enforces
method/path policy; the owning service also enforces privilege and ownership.
Platform Config/Discovery services are not business resource servers.

## Provisioning and deployment

Use the committed realm and client templates through the
[Keycloak setup guide](../../infra/local-dev/keycloak/README.md). Existing realms
need explicit Admin Console configuration; restarting does not re-import changes.
Set demo credentials and confidential client secrets through that procedure.

Configure `KEYCLOAK_ISSUER_URI` and `KEYCLOAK_JWK_SET_URI` in the Config Server
process environment. The issuer must exactly match the token's `iss`; JWKS must
be reachable from every resource server. Changing only a Docker port does not
update these URLs. The frontend signs in through Authorization Code with PKCE.
For manual API access, follow [Postman OAuth2 + PKCE](postman-pkce.md).

## Coded security tests

Use Java 21 and run Maven from each module after installing `lib`:

```powershell
.\lib\mvnw.cmd -f lib/pom.xml install
.\config-service\mvnw.cmd -f config-service/pom.xml '-Duser.timezone=UTC' verify
.\api-gateway\mvnw.cmd -f api-gateway/pom.xml '-Duser.timezone=UTC' verify
.\catalog-service\mvnw.cmd -f catalog-service/pom.xml '-Duser.timezone=UTC' verify
```

Config contracts cover all nine resource servers and gateway defaults. Gateway
and common-security tests verify signed token validation and authorities.
Deployment acceptance additionally requires the real realm, issuer, audience,
role mappings, client credentials and owning APIs to be configured correctly.

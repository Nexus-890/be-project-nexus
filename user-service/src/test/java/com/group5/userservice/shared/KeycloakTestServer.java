package com.group5.userservice.shared;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** A disposable Keycloak with the project realm, configured through its Admin API for the test JVM. */
public final class KeycloakTestServer {
    public static final String CLIENT_SECRET = random(32);
    public static final String DEMO_ADMIN = "admin@nexus.local";
    public static final String DEMO_ADMIN_PASSWORD = random(16);
    private static final String ADMIN = "test-admin";
    private static final String ADMIN_PASSWORD = random(24);
    private static final String REDIRECT = "http://localhost:3000/user-service-test-callback";
    private static final Path KEYCLOAK_DIR = Path.of("..", "infra", "local-dev", "keycloak").toAbsolutePath().normalize();
    private static final Set<UUID> DEMO_USERS = Set.of(
            UUID.fromString("68000000-0000-4000-8000-000000000001"),
            UUID.fromString("68000000-0000-4000-8000-000000000002"),
            UUID.fromString("68000000-0000-4000-8000-000000000003"));
    private static final Pattern FORM = Pattern.compile("<form\\b[^>]*>");
    private static final Pattern ACTION = Pattern.compile("action=\"([^\"]*)\"");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Pattern ACTION_LINK = Pattern.compile("https?://[^\\s\"<>]*/login-actions/action-token[^\\s\"<>]*");
    private static final Pattern PROCEED_LINK = Pattern.compile("href=\"([^\"]*login-actions/action-token[^\"]*)\"");
    private static final Network NETWORK = Network.newNetwork();
    private static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.31")
            .withNetwork(NETWORK)
            .withNetworkAliases("mailpit")
            .withExposedPorts(8025, 1025)
            .waitingFor(Wait.forHttp("/livez").forPort(8025));
    private static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("quay.io/keycloak/keycloak:26.7.5")
            .withNetwork(NETWORK)
            .withEnv("NEXUS_SMTP_HOST", "mailpit")
            .withEnv("NEXUS_SMTP_PORT", "1025")
            .withCommand("start-dev", "--import-realm")
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", ADMIN)
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", ADMIN_PASSWORD)
            .withCopyFileToContainer(MountableFile.forHostPath(KEYCLOAK_DIR.resolve("realm-nexus.json")),
                    "/opt/keycloak/data/import/nexus-realm.json")
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/realms/nexus/.well-known/openid-configuration")
                    .forPort(8080)
                    .withStartupTimeout(Duration.ofMinutes(4)));

    static {
        MAILPIT.start();
        KEYCLOAK.start();
        seed();
    }

    private KeycloakTestServer() {
    }

    public static String baseUrl() {
        return "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080);
    }

    public static String issuer() {
        return baseUrl() + "/realms/nexus";
    }

    public static String jwkSetUri() {
        return issuer() + "/protocol/openid-connect/certs";
    }

    public static String smtpHost() {
        return MAILPIT.getHost();
    }

    public static int smtpPort() {
        return MAILPIT.getMappedPort(1025);
    }

    public static int sessionCount(UUID userId) {
        return admin("GET", "/users/" + userId + "/sessions", null).size();
    }

    public static void deleteAllMail() {
        mailpit("DELETE", "/api/v1/messages");
    }

    /** Text bodies of the mail Mailpit received for this address, newest first. */
    public static List<String> mailTo(String email) {
        List<String> bodies = new ArrayList<>();
        JsonNode found = mailpit("GET", "/api/v1/search?query="
                + URLEncoder.encode("to:\"" + email + "\"", StandardCharsets.UTF_8));
        for (JsonNode message : found.get("messages")) {
            bodies.add(mailpit("GET", "/api/v1/message/" + message.get("ID").asString()).get("Text").asString());
        }
        return bodies;
    }

    public static String actionLink(String mailText) {
        Matcher link = ACTION_LINK.matcher(mailText);
        if (!link.find()) {
            throw new IllegalStateException("Expected a Keycloak action link in the email");
        }
        return link.group().replace("&amp;", "&");
    }

    /** Opens an emailed Keycloak action link like a browser and returns the last page. */
    public static String openActionLink(String link) throws Exception {
        Map<String, String> cookies = new LinkedHashMap<>();
        String next = link;
        String body = "";
        for (int step = 0; step < 5 && next != null; step++) {
            HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(next)).GET(), cookies);
            body = response.body();
            String location = response.headers().firstValue("Location").orElse(null);
            if (response.statusCode() / 100 == 3 && location != null && !location.startsWith("http://localhost:3000")) {
                next = URI.create(next).resolve(location).toString();
            } else {
                Matcher proceed = PROCEED_LINK.matcher(body);
                next = response.statusCode() == 200 && proceed.find()
                        ? URI.create(next).resolve(proceed.group(1).replace("&amp;", "&")).toString() : null;
            }
        }
        return body;
    }

    public static void deleteRegisteredUsers() {
        for (JsonNode user : admin("GET", "/users?briefRepresentation=true&max=1000", null)) {
            UUID id = UUID.fromString(user.get("id").asString());
            if (!DEMO_USERS.contains(id)) {
                admin("DELETE", "/users/" + id, null);
            }
        }
    }

    public static Optional<UUID> userIdByEmail(String email) {
        JsonNode users = admin("GET", "/users?exact=true&briefRepresentation=true&email="
                + URLEncoder.encode(email, StandardCharsets.UTF_8), null);
        return users.isEmpty() ? Optional.empty() : Optional.of(UUID.fromString(users.get(0).get("id").asString()));
    }

    public static int registeredUserCount() {
        int count = 0;
        for (JsonNode user : admin("GET", "/users?briefRepresentation=true&max=1000", null)) {
            if (!DEMO_USERS.contains(UUID.fromString(user.get("id").asString()))) {
                count++;
            }
        }
        return count;
    }

    public static List<String> realmRoles(UUID userId) {
        List<String> roles = new ArrayList<>();
        admin("GET", "/users/" + userId + "/role-mappings/realm", null)
                .forEach(role -> roles.add(role.get("name").asString()));
        return roles;
    }

    public static boolean bruteForceLocked(UUID userId) {
        return admin("GET", "/attack-detection/brute-force/users/" + userId, null).get("disabled").asBoolean();
    }

    public static boolean emailVerified(UUID userId) {
        return admin("GET", "/users/" + userId, null).get("emailVerified").asBoolean();
    }

    public static void markEmailVerified(UUID userId) {
        ObjectNode user = (ObjectNode) admin("GET", "/users/" + userId, null);
        user.put("emailVerified", true);
        user.putArray("requiredActions");
        admin("PUT", "/users/" + userId, user.toString());
    }

    /** Submits a wrong password through the browser login form, which Keycloak counts as a failed login. */
    public static void failSignIn(String username) throws Exception {
        HttpResponse<String> login = submitLogin(username, random(12), challenge(random(48)), new LinkedHashMap<>());
        if (login.statusCode() != 200) {
            throw new IllegalStateException("Expected the login page again, got HTTP " + login.statusCode());
        }
    }

    /** Signs in through the browser Authorization Code + PKCE flow and returns the access token. */
    public static String signIn(String username, String password) throws Exception {
        String verifier = random(48);
        Map<String, String> cookies = new LinkedHashMap<>();
        HttpResponse<String> login = submitLogin(username, password, challenge(verifier), cookies);
        String location = login.headers().firstValue("Location").orElse("");
        if (login.statusCode() != 302 || !location.startsWith(REDIRECT)) {
            throw new IllegalStateException("Keycloak sign-in failed with HTTP " + login.statusCode());
        }
        String code = query(URI.create(location)).get("code");

        HttpResponse<String> token = send(HttpRequest.newBuilder(URI.create(issuer() + "/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(Map.of(
                        "grant_type", "authorization_code", "client_id", "nexus-web", "redirect_uri", REDIRECT,
                        "code", code, "code_verifier", verifier)))), cookies);
        if (token.statusCode() != 200) {
            throw new IllegalStateException("Keycloak code exchange failed with HTTP " + token.statusCode());
        }
        return JSON.readTree(token.body()).get("access_token").asString();
    }

    private static HttpResponse<String> submitLogin(String username, String password, String challenge,
                                                    Map<String, String> cookies) throws Exception {
        HttpResponse<String> page = send(HttpRequest.newBuilder(URI.create(issuer() + "/protocol/openid-connect/auth?"
                + form(Map.of("client_id", "nexus-web", "response_type", "code", "scope", "openid",
                "redirect_uri", REDIRECT, "state", "test-state", "code_challenge", challenge,
                "code_challenge_method", "S256")))).GET(), cookies);
        return send(HttpRequest.newBuilder(URI.create(loginAction(page.body())))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(Map.of(
                        "username", username, "password", password, "credentialId", "")))), cookies);
    }

    private static String challenge(String verifier) throws Exception {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    }

    private static void seed() {
        // Realm policies, SMTP, roles and privilege scopes come from the actual import.
        // Configure only this disposable realm's credentials through Keycloak's Admin API.
        Map<String, String> users = Map.of(
                "68000000-0000-4000-8000-000000000001", DEMO_ADMIN,
                "68000000-0000-4000-8000-000000000002", "seller@nexus.local",
                "68000000-0000-4000-8000-000000000003", "buyer@nexus.local");
        for (var user : users.entrySet()) {
            JsonNode imported = admin("GET", "/users/" + user.getKey(), null);
            if (!user.getValue().equals(imported.get("username").asString())) {
                throw new IllegalStateException("Unexpected imported demo identity: " + user.getKey());
            }
        }
        for (var user : users.entrySet()) {
            ObjectNode credential = JSON.createObjectNode()
                    .put("type", "password")
                    .put("value", user.getValue().equals(DEMO_ADMIN) ? DEMO_ADMIN_PASSWORD : random(16))
                    .put("temporary", false);
            admin("PUT", "/users/" + user.getKey() + "/reset-password", credential.toString());
        }

        ObjectNode client = JSON.createObjectNode()
                .put("clientId", "user-service")
                .put("enabled", true)
                .put("publicClient", false)
                .put("serviceAccountsEnabled", true)
                .put("standardFlowEnabled", false)
                .put("implicitFlowEnabled", false)
                .put("directAccessGrantsEnabled", true)
                .put("clientAuthenticatorType", "client-secret")
                .put("secret", CLIENT_SECRET);
        admin("POST", "/clients", client.toString());
        String clientId = clientId("user-service");
        String managementId = clientId("realm-management");
        String accountId = admin("GET", "/clients/" + clientId + "/service-account-user", null)
                .get("id").asString();
        var roles = JSON.createArrayNode();
        for (String role : List.of("manage-users", "view-users", "query-users", "view-realm",
                "query-clients", "view-clients")) {
            roles.add(admin("GET", "/clients/" + managementId + "/roles/" + role, null));
        }
        admin("POST", "/users/" + accountId + "/role-mappings/clients/" + managementId, roles.toString());
    }

    private static String clientId(String name) {
        JsonNode clients = admin("GET", "/clients?clientId=" + name, null);
        if (clients.size() != 1) {
            throw new IllegalStateException("Expected one imported Keycloak client: " + name);
        }
        return clients.get(0).get("id").asString();
    }

    private static JsonNode mailpit(String method, String path) {
        try {
            HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create("http://" + MAILPIT.getHost() + ":"
                    + MAILPIT.getMappedPort(8025) + path)).method(method, HttpRequest.BodyPublishers.noBody()), null);
            if (response.statusCode() >= 300) {
                throw new IllegalStateException(method + " " + path + " returned HTTP " + response.statusCode());
            }
            return response.body().trim().startsWith("{") ? JSON.readTree(response.body()) : JSON.createObjectNode();
        } catch (Exception exception) {
            throw new IllegalStateException("Mailpit call failed: " + method + " " + path, exception);
        }
    }

    private static JsonNode admin(String method, String path, String json) {
        try {
            HttpResponse<String> token = send(HttpRequest.newBuilder(
                            URI.create(baseUrl() + "/realms/master/protocol/openid-connect/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form(Map.of("grant_type", "password",
                            "client_id", "admin-cli", "username", ADMIN, "password", ADMIN_PASSWORD)))), null);
            String accessToken = JSON.readTree(token.body()).get("access_token").asString();
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl() + "/admin/realms/nexus" + path))
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Content-Type", "application/json")
                    .method(method, json == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(json));
            HttpResponse<String> response = send(request, null);
            if (response.statusCode() >= 300) {
                throw new IllegalStateException(method + " " + path + " returned HTTP " + response.statusCode());
            }
            return response.body().isBlank() ? JSON.createArrayNode() : JSON.readTree(response.body());
        } catch (Exception exception) {
            throw new IllegalStateException("Keycloak admin call failed: " + method + " " + path, exception);
        }
    }

    private static HttpResponse<String> send(HttpRequest.Builder request, Map<String, String> cookies)
            throws Exception {
        if (cookies != null && !cookies.isEmpty()) {
            request.header("Cookie", cookies.entrySet().stream()
                    .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                    .collect(Collectors.joining("; ")));
        }
        HttpResponse<String> response = HTTP.send(request.timeout(Duration.ofSeconds(30)).build(),
                HttpResponse.BodyHandlers.ofString());
        if (cookies != null) {
            for (String header : response.headers().allValues("Set-Cookie")) {
                String pair = header.split(";", 2)[0];
                int equals = pair.indexOf('=');
                if (equals > 0) {
                    cookies.put(pair.substring(0, equals).strip(), pair.substring(equals + 1).strip());
                }
            }
        }
        return response;
    }

    private static String loginAction(String html) {
        Matcher forms = FORM.matcher(html);
        while (forms.find()) {
            String tag = forms.group();
            Matcher action = ACTION.matcher(tag);
            if (tag.contains("id=\"kc-form-login\"") && action.find()) {
                return action.group(1).replace("&amp;", "&");
            }
        }
        throw new IllegalStateException("Expected the Keycloak login form");
    }

    private static Map<String, String> query(URI uri) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String pair : uri.getRawQuery().split("&")) {
            String[] parts = pair.split("=", 2);
            values.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                    parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        return values;
    }

    private static String form(Map<String, String> values) {
        return values.entrySet().stream()
                .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static String random(int bytes) {
        byte[] value = new byte[bytes];
        new SecureRandom().nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
}

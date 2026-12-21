package com.aitesting.petstore.api;

import com.aitesting.shared.assertions.ResponseValidator;
import com.aitesting.shared.config.BaseConfig;
import com.aitesting.shared.dataprovider.TestDataFactory;
import com.aitesting.shared.http.ApiClient;
import com.aitesting.shared.reporting.AllureHelper;
import com.aitesting.shared.testing.KnownIssue;
import io.qameta.allure.*;
import io.restassured.response.Response;
import org.testng.Assert;
import org.testng.annotations.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * UserTests covers all operations on the PetStore /user endpoint.
 *
 * Test coverage matrix:
 *   POST   /user                   — create single user (200)
 *   POST   /user/createWithArray   — bulk create users (200)
 *   GET    /user/{username}        — found (200), not found (404)
 *   PUT    /user/{username}        — update user (200)
 *   PUT    /user/{username}        — different id in body (400 or saved; skips on upstream #263)
 *   DELETE /user/{username}        — delete (200), not found (404)
 *   GET    /user/login             — valid credentials (200), invalid (400)
 *   GET    /user/logout            — always 200
 */
@Epic("PetStore API")
@Feature("User Endpoint")
public class UserTests {

    // Usernames created by the current test; deleted in cleanupCreatedUsers()
    private final List<String> createdUsernames = new ArrayList<>();

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    @BeforeClass(alwaysRun = true)
    public void suiteSetup() {
        AllureHelper.description("Full CRUD coverage for /user endpoint including login/logout flows");
    }

    @AfterMethod(alwaysRun = true)
    public void cleanupCreatedUsers() {
        // Best-effort cleanup: delete every user this test created, ignoring failures
        for (String username : createdUsernames) {
            try {
                ApiClient.DEFAULT.delete("/user/" + username);
            } catch (Exception ignored) {
                // Cleanup must never fail the run
            }
        }
        createdUsernames.clear();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** POSTs a new user, asserts 200, records its username for cleanup, and returns it. */
    private String createUser() {
        return (String) createUserRecord().get("username");
    }

    /** POSTs a new user, asserts 200, records its username for cleanup, and returns the payload sent. */
    private Map<String, Object> createUserRecord() {
        Map<String, Object> payload = PetTestDataFactory.userPayload();
        String username = (String) payload.get("username");

        Response response = ApiClient.DEFAULT.post("/user", payload);
        AllureHelper.attachResponse("POST /user (setup)", response);

        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS)
                .hasField("message");

        createdUsernames.add(username);
        return payload;
    }

    // ── POST /user ────────────────────────────────────────────────────────────

    @Test
    @Story("Create User")
    @Severity(SeverityLevel.BLOCKER)
    @Description("POST /user with a valid payload should return 200 and the created user ID as the message.")
    public void createUser_happyPath() {
        Map<String, Object> payload = PetTestDataFactory.userPayload();
        String username = (String) payload.get("username");
        AllureHelper.parameter("Username", username);

        AllureHelper.step("POST /user with valid payload", () -> {
            Response response = ApiClient.DEFAULT.post("/user", payload);
            AllureHelper.attachResponse("POST /user", response);

            ResponseValidator.from(response)
                    .statusCode(200)
                    .withinSla(BaseConfig.LIVE_API_SLA_MS)
                    // PetStore returns {"code":200,"type":"unknown","message":"<id from the payload>"}
                    .fieldEquals("message", String.valueOf(payload.get("id")));

            createdUsernames.add(username);
        });
    }

    @Test
    @Story("Create User")
    @Severity(SeverityLevel.NORMAL)
    @Description("POST /user/createWithArray with a list of users should return 200.")
    public void createUsersWithArray_happyPath() {
        List<Map<String, Object>> users = List.of(
                PetTestDataFactory.userPayload(),
                PetTestDataFactory.userPayload()
        );

        Response response = ApiClient.DEFAULT.post("/user/createWithArray", users);
        AllureHelper.attachResponse("POST /user/createWithArray", response);

        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS);
    }

    @Test
    @Story("Create User")
    @Severity(SeverityLevel.NORMAL)
    @Description("POST /user/createWithList with a list of users should return 200.")
    public void createUsersWithList_happyPath() {
        List<Map<String, Object>> users = List.of(
                PetTestDataFactory.userPayload(),
                PetTestDataFactory.userPayload(),
                PetTestDataFactory.userPayload()
        );

        Response response = ApiClient.DEFAULT.post("/user/createWithList", users);
        AllureHelper.attachResponse("POST /user/createWithList", response);

        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS);
    }

    // ── GET /user/{username} ──────────────────────────────────────────────────

    @Test
    @Story("Get User")
    @Severity(SeverityLevel.BLOCKER)
    @Description("GET /user/{username} for an existing user should return 200 with user data.")
    public void getUserByUsername_found() {
        String createdUsername = createUser();
        AllureHelper.parameter("Username", createdUsername);

        Response response = ApiClient.DEFAULT.get("/user/" + createdUsername);
        AllureHelper.attachResponse("GET /user/" + createdUsername, response);

        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS)
                .hasField("id")
                .hasField("username")
                .hasField("email")
                .fieldEquals("username", createdUsername);
    }

    @Test
    @Story("Get User")
    @Severity(SeverityLevel.CRITICAL)
    @Description("GET /user/{username} for a non-existent username should return 404.")
    public void getUserByUsername_notFound() {
        String ghost = "user_does_not_exist_" + TestDataFactory.randomId();
        AllureHelper.parameter("Ghost Username", ghost);

        Response response = ApiClient.DEFAULT.get("/user/" + ghost);
        AllureHelper.attachResponse("GET /user (not found)", response);

        ResponseValidator.from(response)
                .statusCode(404)
                .withinSla(BaseConfig.LIVE_API_SLA_MS);
    }

    // ── PUT /user/{username} ──────────────────────────────────────────────────

    @Test
    @Story("Update User")
    @Severity(SeverityLevel.CRITICAL)
    @Description("PUT /user/{username} with updated fields should return 200 and save the new values.")
    public void updateUser_happyPath() {
        Map<String, Object> created = createUserRecord();
        String createdUsername = (String) created.get("username");
        // Keep the same id and username so the server updates this record.
        // Public PetStore (2026.12.18): a PUT with a different id returns 200 but the
        // GET by username still shows the old values, so the id must be kept.
        // Reported upstream: https://github.com/swagger-api/swagger-petstore/issues/263
        Map<String, Object> updatedPayload = new HashMap<>(PetTestDataFactory.userPayload());
        updatedPayload.put("id", created.get("id"));
        updatedPayload.put("username", createdUsername);
        updatedPayload.put("firstName", "UpdatedFirst");
        AllureHelper.parameter("Username", createdUsername);

        Response response = ApiClient.DEFAULT.put("/user/" + createdUsername, updatedPayload);
        AllureHelper.attachResponse("PUT /user/" + createdUsername, response);

        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS);

        // Read the record back to prove the update was saved
        Response saved = ApiClient.DEFAULT.get("/user/" + createdUsername);
        AllureHelper.attachResponse("GET /user/" + createdUsername + " (after update)", saved);

        ResponseValidator.from(saved)
                .statusCode(200)
                .fieldEquals("id", updatedPayload.get("id"))
                .fieldEquals("username", createdUsername)
                .fieldEquals("firstName", "UpdatedFirst")
                .fieldEquals("lastName", updatedPayload.get("lastName"))
                .fieldEquals("email", updatedPayload.get("email"));
    }

    @Test
    @Story("Update User")
    @Severity(SeverityLevel.NORMAL)
    @Issue("https://github.com/swagger-api/swagger-petstore/issues/263")
    @Description("PUT /user/{username} with a different id in the body should either save the update or return 400. "
            + "Skips (known upstream issue #263) only when the PUT returns 200 and the GET still shows the old firstName.")
    public void updateUser_differentId_knownIssue263() {
        Map<String, Object> created = createUserRecord();
        String createdUsername = (String) created.get("username");
        String oldFirstName = (String) created.get("firstName");
        long differentId = ((Number) created.get("id")).longValue() + 1;

        Map<String, Object> updatedPayload = new HashMap<>(PetTestDataFactory.userPayload());
        updatedPayload.put("id", differentId);
        updatedPayload.put("username", createdUsername);
        updatedPayload.put("firstName", "UpdatedFirst");
        AllureHelper.parameter("Username", createdUsername);
        AllureHelper.parameter("Created id", created.get("id"));
        AllureHelper.parameter("PUT id", differentId);

        Response put = ApiClient.DEFAULT.put("/user/" + createdUsername, updatedPayload);
        AllureHelper.attachResponse("PUT /user/" + createdUsername + " (different id)", put);

        Response saved = ApiClient.DEFAULT.get("/user/" + createdUsername);
        AllureHelper.attachResponse("GET /user/" + createdUsername + " (after update)", saved);

        String savedFirstName = saved.statusCode() == 200 ? saved.jsonPath().getString("firstName") : null;

        // Bug signature: the PUT reports success but the record was not changed.
        boolean bugSeen = put.statusCode() == 200 && oldFirstName != null && oldFirstName.equals(savedFirstName);
        KnownIssue.skipIfUpstream(bugSeen,
                "https://github.com/swagger-api/swagger-petstore/issues/263",
                "the update saved or a 400",
                "200 but GET shows the old firstName",
                "swagger-petstore 1.0.9 (Docker) and the public site");

        // Correct behavior: reject the mismatched id, or save the update.
        boolean rejected = put.statusCode() == 400;
        boolean updateSaved = "UpdatedFirst".equals(savedFirstName);
        Assert.assertTrue(rejected || updateSaved,
                "Expected PUT 400 or GET firstName 'UpdatedFirst', but PUT returned " + put.statusCode()
                        + ", GET returned " + saved.statusCode() + " with firstName '" + savedFirstName
                        + "' (created firstName '" + oldFirstName + "')");
    }

    // ── GET /user/login ───────────────────────────────────────────────────────

    @Test
    @Story("Login / Logout")
    @Severity(SeverityLevel.CRITICAL)
    @Description("GET /user/login with valid credentials should return 200 and a session token.")
    public void login_validCredentials() {
        // PetStore accepts any non-blank username/password
        Response response = ApiClient.DEFAULT.get("/user/login",
                Map.of("username", "testuser", "password", "password123"));
        AllureHelper.attachResponse("GET /user/login", response);

        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS)
                .hasField("message");   // message contains the session token
    }

    @Test
    @Story("Login / Logout")
    @Severity(SeverityLevel.NORMAL)
    @Description("GET /user/login with missing credentials returns 200 on the public PetStore (documents actual behavior; a real API should return 400).")
    public void login_missingCredentials_returns200() {
        // No username or password params
        Response response = ApiClient.DEFAULT.get("/user/login");
        AllureHelper.attachResponse("GET /user/login (missing creds)", response);

        // PetStore public API returns 200 even without creds — document actual behavior
        // In a real API this should assert 400; adjust per your target system
        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS);
    }

    // ── GET /user/logout ──────────────────────────────────────────────────────

    @Test
    @Story("Login / Logout")
    @Severity(SeverityLevel.NORMAL)
    @Description("GET /user/logout should always return 200.")
    public void logout_happyPath() {
        Response response = ApiClient.DEFAULT.get("/user/logout");
        AllureHelper.attachResponse("GET /user/logout", response);

        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS);
    }

    // ── DELETE /user/{username} ───────────────────────────────────────────────

    @Test
    @Story("Delete User")
    @Severity(SeverityLevel.CRITICAL)
    @Description("DELETE /user/{username} for an existing user should return 200.")
    public void deleteUser_happyPath() {
        String createdUsername = createUser();
        AllureHelper.parameter("Username to delete", createdUsername);

        Response response = ApiClient.DEFAULT.delete("/user/" + createdUsername);
        AllureHelper.attachResponse("DELETE /user/" + createdUsername, response);

        ResponseValidator.from(response)
                .statusCode(200)
                .withinSla(BaseConfig.LIVE_API_SLA_MS);

        // Confirm deletion — GET should now return 404
        // Public PetStore returned 404 on the GET right after delete in 3 of 3 runs (2026.11.20)
        Response verify = ApiClient.DEFAULT.get("/user/" + createdUsername);
        AllureHelper.attachResponse("GET /user/" + createdUsername + " (after delete)", verify);
        ResponseValidator.from(verify).statusCode(404);

        // Already deleted, so teardown has nothing left to clean up
        createdUsernames.remove(createdUsername);
    }

    @Test
    @Story("Delete User")
    @Severity(SeverityLevel.NORMAL)
    @Description("DELETE /user/{username} for a non-existent user should return 404.")
    public void deleteUser_notFound() {
        String ghost = "ghost_user_" + TestDataFactory.randomId();

        Response response = ApiClient.DEFAULT.delete("/user/" + ghost);
        AllureHelper.attachResponse("DELETE /user (not found)", response);

        ResponseValidator.from(response).statusCode(404);
    }
}

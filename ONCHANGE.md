# ONCHANGE

A running log of checks and changes.

## 2026.10.22

### Checked: JAVA_HOME in ~/.zshrc

* Time: about 11:16 PM Pacific
* Item: `export JAVA_HOME=$(/usr/libexec/java_home -v 17.0.5)`
* Result: Already present in `~/.zshrc`. No change needed.
* Checked by: Neil, on his own machine.
* Why it matters: Without it, Maven can pick up JDK 25 and Lombok fails to compile. JDK 17 is the version this project uses.
* Action taken: None.

## 2026.10.30

### Fixed: AsyncApiClientTest failing in CI

* Failure: All 28 tests in `AsyncApiClientTest` failed with "It is not possible to mock static methods of java.lang.Thread".
* Cause: Mockito does not allow `mockStatic(Thread.class)`, so the `withSuppressedSideEffects` helper and the backoff tests could never run.
* Fix: Added a package-private `Sleeper` seam in `AsyncApiClient` (`static volatile Sleeper sleeper = Thread::sleep`). Tests swap in a recorder in `@BeforeEach`, restore it in `@AfterEach`, and the backoff tests assert on the recorded `sleeps` list. Polling behavior is unchanged.
* Also fixed: Four timeout tests (maxWaitSeconds=0) stubbed `api.get` but never poll, which Mockito strict stubs reported as UnnecessaryStubbing. Removed the unused stubs.
* Result: 28/28 pass in milliseconds. Full `mvn clean test -pl api -am` passes (95 run, 1 known skip).

## 2026.11.01

### Fixed: PatientTests intermittent SLA failure in CI

* Failure: `PatientTests.createPatient_validAdult_returns201` failed intermittently with "Response time 3199ms exceeded SLA 3000ms". The retry added in 3852946 (`rerunFailingTestsCount=1`) did not fix it.
* Cause: The test calls the live public HAPI FHIR server, but it shared the strict 3000ms `RESPONSE_TIME_SLA_MS` used for WireMock-backed tests. We do not control live server latency, so a hard 3000ms limit fails whenever HAPI is a little slow.
* Fix: Added `BaseConfig.LIVE_API_SLA_MS` (default 8000, env var `LIVE_API_SLA_MS`, also set in `ci.yml`) and a `ResponseValidator.withinSla(long maxMillis)` overload. `withinSla()` now delegates to it with `RESPONSE_TIME_SLA_MS`. Live-server test classes (PatientTests, EncounterTests via `forFhirApi()`; PetTests, StoreTests, UserTests via `ApiClient.DEFAULT`, the same live PetStore URL as `forPrimaryApi()`) now use `withinSla(BaseConfig.LIVE_API_SLA_MS)`. WireMock tests keep the strict 3000ms. `rerunFailingTestsCount=1` stays in `api/pom.xml`.
* Test: Added `ResponseValidatorTest` (mocked `Response.getTime()`): under the limit passes, over the limit throws an AssertionError naming the limit.
* Result: `mvn clean test -pl api -am` on JDK 17 passes. Shared 29 run, 0 failures. API 95 run, 0 failures, 1 known skip.
* Next: replace live Patient create with WireMock (Option C) and run live tests in a non-blocking job.

## 2026.11.13

### Added: Selenium (Java) UI tests mirroring the Playwright PetStore UI tests

* Goal: Show the same 8 PetStore Swagger UI scenarios in both Playwright and Selenium. Option A layout: test scope, inside the `api` module.
* Dependency: `org.seleniumhq.selenium:selenium-java:4.52.0` (test scope) in `api/pom.xml`. No WebDriverManager. Selenium Manager resolves chromedriver.
* Utilities (`api/src/test/java/com/aitesting/ui/selenium/`): `DriverFactory` (ThreadLocal ChromeDriver, headless when CI=true or HEADLESS=true, timeouts and viewport from `UIConfig`), `SeleniumBasePage` (WebDriverWait plus ExpectedConditions, no Thread.sleep, no implicit wait), `SeleniumScreenshotHelper` (failure screenshot saved and attached to Allure).
* Page objects (`petstore/selenium/pages/`): `SwaggerHomePageSelenium`, `PetEndpointPageSelenium`. Locators copied unchanged from the Playwright page objects.
* Tests: `PetStoreSeleniumTests` (same scenarios and assertions as `PetStoreUITests`), registered in `testng.xml`.
* CI: `CI: "true"` set explicitly on the api test step so Selenium runs headless. No new secrets.
* Locator changes: None. All selectors passed against the live Swagger DOM on the first run.
* Result: `mvn clean test -pl api -am` on JDK 17 passes. Shared 29 run, 0 failures. API 103 run, 0 failures, 1 known skip. Headless run with CI=true: Selenium 8/8 (22.4s), Playwright 8/8 (20.8s).
* Docs: README (test count, Selenium UI row, structure diagram), `docs/playbooks/selenium_vs_playwright.md`.

### Fixed: Live FHIR tests no longer block CI

* Failure: `PatientTests.createPatient_validAdult_returns201` failed in CI again. The live public HAPI FHIR server took 12569ms (about 12.5s) against the 8000ms (8s) `LIVE_API_SLA_MS`.
* Why raising the limit is the wrong fix: We already raised it once (3s to 8s on 2026.11.01). HAPI is a shared public sandbox and its latency is outside our control, so any limit we pick will eventually be breached. Raising it each time makes the SLA meaningless and would hide real regressions, while the gate still fails on noise we cannot fix.
* Fix: Tagged `PatientTests` and `EncounterTests` (the only `forFhirApi()` users) with class-level `@Test(groups = "live")`. TestNG merges this into every `@Test` method; verified all 15 methods ran in the live suite. WireMock tests (ClaimTests, PriorAuthTests) and PetStore tests are untagged. No other test depends on data they create.
* Suites: `testng.xml` now has `<groups><run><exclude name="live"/></run></groups>` (Surefire ignores `groups`/`excludedGroups` when `suiteXmlFiles` is set, so the exclusion lives in the suite file). New `testng-live.xml` runs only group `live`. `api/pom.xml` selects the suite via the `testng.suite` property (default `testng.xml`).
* CI: `build-and-test` stays the gate and skips live tests. New `live-fhir-tests` job runs `testng-live.xml` with `continue-on-error: true`, same JDK 17 setup, `LIVE_API_SLA_MS: "8000"`. No new secrets.
* Assertions and limits: unchanged.
* Result: `mvn clean test -pl api -am` on JDK 17: Shared 29 run, 0 failures. API gate 88 run, 0 failures, 0 skipped (was 103; the 15 live tests and the known Encounter skip moved out). Live suite: 15 run, 0 failures, 1 known skip (`getEncounter_found_returns200`), 11.7s. No HAPI calls in the gate, including the live classes' `@BeforeClass` setup.
* Next: WireMock for FHIR Patient create (Option C).

## 2026.11.17

### Chore: Dependabot, unused MAX_RETRIES removed, pattern comments fixed

* Added `.github/dependabot.yml`: weekly (Monday) updates for Maven (limit 5 open PRs, minor and patch grouped as `maven-minor-patch`) and GitHub Actions. Why: so dependencies stop going stale silently.
* Removed `MAX_RETRIES`: the field in `BaseConfig`, the line (and its comment) in `api/src/test/resources/config/default.properties`, and the README config row. Why: it was documented but never implemented. Grep confirmed no Java code read it.
* Corrected Javadoc only, no code changes. `ApiClientFactory` now says "Static Factory Methods" instead of "Interface Segregation Principle" / "ISP compliant". `AuthHelper` examples now use an `ApiClient` instance (`api.given()`) instead of the removed static `ApiClient.given()`. Why: so pattern names match the code.
* Result: `mvn -q clean verify -Dtestng.suite=src/test/resources/testng.xml` on JDK 17 passes. Shared 29 run, 0 failures. API 88 run, 0 failures, 0 skipped. (On JDK 25 the shared `AsyncApiClientTest` fails because Mockito cannot mock `ApiClient`. That is the known JDK issue from 2026.10.22, not caused by this change.)

### Build and CI: enforce JDK 17 to 21; AI job uploads tests for review

* Added `maven-enforcer-plugin` 3.7.0 to the root `pom.xml` `<build><plugins>` so it runs for every module. Execution `enforce-java` (goal `enforce`, default `validate` phase) with `requireJavaVersion` `[17,22)` and `requireMavenVersion` `[3.8,)`. Why: running on the wrong JDK (for example JDK 25) used to fail later with a confusing Mockito error. Now it fails right away with a clear message saying how to set JAVA_HOME.
* `ci.yml` job `generate-tests`: the generator now reads the spec from `https://petstore.swagger.io/v2/swagger.json`, because the local `petstore-openapi.json` does not exist in the repo. The "Commit generated tests" step (`git push`) is replaced with `actions/upload-artifact@v4` (`ai-generated-tests`, `if-no-files-found: warn`, 14-day retention). Permissions are now `contents: read`. Why: AI-generated tests should get a human review and never be pushed straight to main.
* Test code: unchanged.
* Result: on JDK 17.0.5, `mvn -q clean verify` passes. Shared 29 run, 0 failures. API 88 run, 0 failures, 0 skipped. On JDK 25.0.2, `mvn -q validate` fails right away (exit 1) with the enforcer message.

## 2026.11.18

### Build: Maven wrapper added

* Ran `mvn -N wrapper:wrapper` on JDK 17. Committed `mvnw` (executable, mode 100755 in git), `mvnw.cmd` and `.mvn/wrapper/maven-wrapper.properties` (wrapper 3.3.4, Maven 3.9.14). Why: everyone, including CI later, builds with the same Maven version. Use `./mvnw` instead of `mvn`.
* CI: unchanged in this commit.

### Test: PetTests no longer depends on test order

* Problem: `getPetById_found`, `updatePet_happyPath` and `deletePet_happyPath` used `dependsOnMethods = "createPet_happyPath"` and a shared `createdPetId` field, so they could not run alone or in any other order. If the create test failed, the others were skipped.
* Fix: Added a private helper `createPet(name, status)` that POSTs `PetTestDataFactory.petPayload(name, status)`, asserts 200, records the id in `createdPetIds` and returns it. Each of the three tests now creates its own pet. `createPet_happyPath` keeps its own POST and checks, then records the id. `deletePet_happyPath` removes its id from the list after a successful delete. `@AfterMethod(alwaysRun = true)` deletes every recorded id (best effort, failures ignored) and clears the list. It replaces the old `@AfterClass` cleanup. All `priority` and `dependsOnMethods` attributes are gone from the class.
* Assertions: unchanged.
* This is the pattern for the other test classes that still rely on test order.
* Known gap, left for a later fix: `getPetById_notFound` accepts 404 or 200, so it can never fail. Not changed in this commit.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 29 run, 0 failures. API 88 run, 0 failures, 0 skipped (same as before). Each test passes alone, for example `./mvnw -q -pl api -am test -Dtest=PetTests#getPetById_found -Dsurefire.failIfNoSpecifiedTests=false` (also `updatePet_happyPath`, `deletePet_happyPath`).
* Note: `-am` is required. Without it, Maven uses an old `shared` jar from `~/.m2` and the test fails with `NoSuchFieldError: DEFAULT`.

## 2026.11.19

### Test: PetTests.getPetById_notFound now asserts 404 on a deleted pet

* Problem: The test used the fixed id from `TestDataFactory.nonExistentId()` (999999999) and accepted 404 or 200. Anyone can create that id on the public PetStore, so the test could never fail. This was the known gap noted on 2026.11.18.
* Fix: The test creates a pet with the `createPet(...)` helper, DELETEs it, asserts the delete returned 200, and removes the id from `createdPetIds`. It then GETs `/pet/{thatId}` and asserts 404 only, with `ResponseValidator`. The `@Description` now says it checks a pet that was just deleted.
* Unchanged: `deletePet_notFound` (it still accepts 404 or 200).

### Test: PatientTests no longer depends on test order

* Problem: `getPatient_found_returns200` and `updatePatient_changePhone_returns200` used `dependsOnMethods = "createPatient_validAdult_returns201"` and a shared static `createdPatientId`, so they could not run alone. If the create test failed, both were skipped.
* Fix: Same pattern as PetTests. Added a private helper `createAdultPatient()` that POSTs `FhirTestDataFactory.adultPatient()` with the same checks as the create test (201, `LIVE_API_SLA_MS`, resource type Patient, has id, complete patient structure), records the id in `createdPatientIds` and returns it. Both tests create their own patient first. `createPatient_validAdult_returns201` also records its id. `@AfterMethod(alwaysRun = true)` deletes every recorded id (best effort, failures ignored) and clears the list. It replaces the old `@AfterClass` cleanup. All `priority` and `dependsOnMethods` attributes are gone from the class. The class-level `@Test(groups = "live")` is unchanged.
* Assertions: unchanged.
* Not changed: `EncounterTests`.

### Result

* On JDK 17, `./mvnw -q clean verify` passes. Shared 29 run, 0 failures. API 88 run, 0 failures, 0 skipped.
* Each test passes alone, run with `./mvnw -q -pl api -am test -Dtest=<Class>#<method> -Dsurefire.failIfNoSpecifiedTests=false`: `PetTests#getPetById_notFound`, `PatientTests#getPatient_found_returns200`, `PatientTests#updatePatient_changePhone_returns200`. The two PatientTests runs call the live HAPI FHIR server. Both passed on the first try, so no rerun was needed.
* Live suite (`-Dtestng.suite=src/test/resources/testng-live.xml`): 15 run, 0 failures, 1 known skip (`getEncounter_found_returns200`).

### Fixed: EncounterTests create returned 400; class now independent

* Problem: Both `createEncounter_*` tests got HTTP 400 from HAPI FHIR but accepted 201 or 400, so they could never fail. `getEncounter_found_returns200` always skipped.
* Cause (from the OperationOutcome): `HAPI-1094: Resource Condition/TEST-COND-001 not found, specified in path: Encounter.diagnosis.condition`. The factory put a reference to a Condition that does not exist into every Encounter. There was also a second, silent bug: `Encounter.classCode` was serialized as `"classCode"`, which HAPI drops as an unknown element. FHIR R4 names it `class`.
* Fix: `@JsonProperty("class")` on `FhirModels.Encounter.classCode`. Removed the dangling `diagnosis` from `FhirTestDataFactory.buildEncounter`. The tests also passed `"Patient/" + id` to a factory that adds `Patient/` itself, which made the reference `Patient/Patient/{id}`. They now pass the bare id.
* Independence: same pattern as PatientTests. Each test creates its own patient (and its own encounter where needed) with the helpers `createPatient()` and `postEncounter(...)`, which assert 201. Ids go into `createdEncounterIds` and `createdPatientIds`. `@AfterMethod(alwaysRun = true)` deletes encounters first, then patients. Removed the static ids, the `"example"` patient fallback, `@AfterClass`, every `priority`, every `dependsOnMethods`, and the `SkipException` in `getEncounter_found_returns200`. The class-level `@Test(groups = "live")` is unchanged.
* Assertions: both `createEncounter_*` tests now assert 201 only.
* Negative test: the old missing-subject test passed only because of the bad Condition reference, since subject is optional (0..1) in FHIR R4. HAPI also accepts a missing `status` (it does not enforce cardinality on create). The test is now `createEncounter_invalidStatus_returns4xx`. It sends `status: "not-a-status"`, which the HAPI parser rejects with 400 (HAPI-1821), and still asserts 4xx. If the server ever returns 201, the id is recorded so cleanup deletes it.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 29 run, 0 failures. API 88 run, 0 failures, 0 skipped. Live suite (`testng-live.xml`): 15 run, 0 failures, 0 skipped. `createEncounter_ambulatory_returns201`, `getEncounter_found_returns200` and `createEncounter_invalidStatus_returns4xx` each pass alone.

## 2026.11.20

### Test: UserTests no longer depends on test order

* Problem: `getUserByUsername_found`, `updateUser_happyPath` and `deleteUser_happyPath` used `dependsOnMethods = "createUser_happyPath"` and a shared `createdUsername` field, so they could not run alone. If the create test failed, the others were skipped.
* Fix: Same pattern as PetTests. Added a private helper `createUser()` that POSTs `PetTestDataFactory.userPayload()` with the same checks as `createUser_happyPath` (200, `LIVE_API_SLA_MS`, has `message`), records the username in `createdUsernames` and returns it. The three tests each create their own user first. `createUser_happyPath` also records its username. `deleteUser_happyPath` removes its username from the list after a successful delete. `@AfterMethod(alwaysRun = true)` deletes every recorded username (best effort, failures ignored) and clears the list. It replaces the old `@AfterClass` cleanup. All `priority` and `dependsOnMethods` attributes are gone from the class.
* Missing-credentials login: `login_missingCredentials` asserted no status, so it could never fail. Renamed to `login_missingCredentials_returns200`, it now asserts `statusCode(200)`, and the `@Description` says this documents public PetStore behavior (a real API should return 400).
* Other assertions: unchanged.

### Test: StoreTests no longer depends on test order

* Problem: `getOrder_found` and `deleteOrder_happyPath` used `dependsOnMethods = "placeOrder_happyPath"` and a shared `createdOrderId` field, so they could not run alone.
* Fix: Same pattern as PetTests. Added a private helper `placeOrder()` with the same payload and checks as `placeOrder_happyPath` (200, `LIVE_API_SLA_MS`, has `id`, status `placed`), which records the id in `createdOrderIds` and returns it. Both tests place their own order first. `placeOrder_happyPath` also records its id. `deleteOrder_happyPath` removes its id after a successful delete. `@AfterMethod(alwaysRun = true)` deletes every recorded order id (best effort, failures ignored) and clears the list. It replaces the old `@AfterClass` cleanup. All `priority` and `dependsOnMethods` attributes are gone from the class.
* `getOrder_notFound`: used the fixed id from `TestDataFactory.nonExistentId()` (999999999), which anyone can create on the public PetStore. It now places an order, DELETEs it (asserts 200), removes the id from the list, then GETs it and asserts 404 only. Same fix as `PetTests.getPetById_notFound`.
* Zero quantity: `placeOrder_zeroQuantity` asserted 2xx while its `@Description` said 400. Renamed to `placeOrder_zeroQuantity_isAccepted`. The `@Description` now says the public PetStore accepts quantity 0. Still asserts `is2xx()`.
* Other assertions: unchanged.

### Result

* On JDK 17, `./mvnw -q clean verify` passes. Shared 29 run, 0 failures. API 88 run, 0 failures, 0 skipped.
* Each test passes alone, run with `./mvnw -q -pl api -am test -Dtest=<Class>#<method> -Dsurefire.failIfNoSpecifiedTests=false` (one test run each): `UserTests#getUserByUsername_found`, `UserTests#updateUser_happyPath`, `UserTests#deleteUser_happyPath`, `StoreTests#getOrder_found`, `StoreTests#deleteOrder_happyPath`, `StoreTests#getOrder_notFound`. These call the live PetStore. All passed on the first try, so no rerun was needed, and no Surefire retries were reported.
* `grep -rn dependsOnMethods api/src/test/java` finds nothing.
* Known gap, not changed: in `deleteUser_happyPath` the post-delete GET (`verify`) is never asserted; the next check repeats the assertion on the DELETE response.
* Fixed later the same day: `deleteUser_happyPath` now asserts `ResponseValidator.from(verify).statusCode(404)` and the duplicate check on the DELETE response is gone. Before the fix, the GET right after delete was logged in 3 runs on its own: 404 (`User not found`) every time, so no retry was added. Result: `./mvnw -q clean verify` passes (shared 29, api 88, 0 failed, 0 skipped) and the test passes alone 3 of 3 times.

### Refactor and fix: AI TestGenerator is unit tested and rejects bad output

* Seam: Added `LlmClient` (`LlmResponse complete(LlmRequest)`), records `LlmRequest(system, user, model, maxTokens)` and `LlmResponse(text, stopReason, inputTokens, outputTokens)`, and `AnthropicLlmClient`. The OkHttp call and the `LLM_API_KEY` check moved out of `TestGenerator` into `AnthropicLlmClient` unchanged (same URL, headers, timeouts, `max_tokens` 8192, no system prompt sent). It now also reads `stop_reason` and `usage.input_tokens` / `usage.output_tokens`. I/O errors are wrapped in `UncheckedIOException` and `TestGenerator` rethrows the `IOException`, so `TestGeneratorRunner` exit codes are unchanged (2 for a missing key, 1 for I/O).
* Constructors: `TestGenerator()` (uses `new AnthropicLlmClient()` and `BaseConfig.AI_OUTPUT_DIR`, as before), `TestGenerator(LlmClient)`, and `TestGenerator(LlmClient, Path outputBaseDir)` for tests. `TestGeneratorRunner` and the CI `generate-tests` job are unchanged.
* Package fix: The prompt asked for `com.aitesting.api.<project>.aigenerated`, but files are written to `.../com/aitesting/api/aigenerated/<project>/`. The prompt now asks for `com.aitesting.api.aigenerated.<project>`. The folder is unchanged (CI uploads it). README path corrected to match.
* Output checks, before anything is written:
  * `stopReason` `max_tokens`: the whole reply is rejected. Only `llm-raw-response.txt` is written, and the reason is logged at ERROR.
  * Per code block, skipped with a WARN naming the reason: package line not exactly `package com.aitesting.api.aigenerated.<project>;`, no `@Test` annotation, no public class name (the name must also be a valid Java identifier, so it cannot point outside the folder), or no closing fence.
  * A final INFO line logs how many blocks were accepted and rejected.
* Tests: Added `shared/src/test/java/com/aitesting/shared/ai/TestGeneratorTest.java` (JUnit 5, `@TempDir`, a `FakeLlmClient` that returns a scripted reply and records the request). 7 tests: valid reply writes one file with the right name and package; `max_tokens` writes no `.java` file; wrong package skipped; no `@Test` skipped; no code blocks saves `llm-raw-response.txt`; the request contains the spec text and the expected package; two valid blocks write two files. The real Anthropic API is never called.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 36 run (was 29), 0 failures. API 88 run, 0 failures, 0 skipped.

## 2026.11.21

### Added: AI TestGenerator rejects generated tests that do not compile

* New class: `com.aitesting.shared.ai.JavaCompileCheck`. `errors(className, source)` compiles one source string in memory with `ToolProvider.getSystemJavaCompiler()` (`-proc:none`, class files to a temp folder that is deleted afterwards) and returns the ERROR diagnostics. An empty list means it compiles.
* Classpath, in order: `surefire.test.class.path` if set; else the URLs of the thread context class loader if it is a `URLClassLoader` (as under `mvn exec:java`); else `java.class.path`. Surefire and exec:java both hide the real project classpath from `java.class.path`. A DEBUG line names the source used.
* No system compiler (JRE only): the check is skipped with one WARN log and every block is treated as compiling.
* TestGenerator: after the package, `@Test` and class-name checks pass, each block is compiled. On errors the block is skipped with WARN `does not compile: line <n>: <first diagnostic>` (multi-line javac messages folded onto one line) and counted as rejected. New constructor `TestGenerator(LlmClient, Path, JavaCompileCheck)`; the others use a real `JavaCompileCheck`.
* Tests (`TestGeneratorTest`, real compile check, no mock): a block using `org.testng.annotations.Test` and `com.aitesting.shared.http.ApiClient` compiles and is written; a block importing `com.aitesting.shared.http.MagicClient` is skipped; a block calling `ApiClient.DEFAULT.teleport(...)` is skipped. Existing fixtures still compile, so none were changed.
* Mutation check: with `errors()` changed to always return no errors, exactly the two new negative tests failed (`missingImport_isSkipped`, `unknownApiClientMethod_isSkipped`). Restored afterwards.
* CI: the `generate-tests` job now runs `mvn exec:java` with `-Dexec.classpathScope=compile`, so TestNG (provided scope in shared) is on the classpath the compile check sees. Not run here (it needs `LLM_API_KEY`; the real API was not called).
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 41 run (was 38), 0 failures. API 88 run, 0 failures, 0 skipped.

### Changed: AI TestGenerator after the first real run

First real run (`claude-sonnet-4-6`, live PetStore spec): 0 accepted, 1 rejected. The single reply hit `stop_reason=max_tokens` at 8192 output tokens, so nothing was written, yet the runner still exited 0. The cut-off class also used methods that do not exist (static `ResponseValidator.assertStatusCode`, `AllureHelper.logStep`, `ApiClient.builder()`, `TestDataFactory.generateSmallImageBytes`).

#### 1. Runner exits 3 when nothing is accepted

* `TestGenerator.generateFromSpec` / `generateFromSpecString` now return `GenerationResult(accepted, rejected)`. A whole-reply rejection (`max_tokens`, or no code blocks) counts as 1 rejected.
* `TestGeneratorRunner.main` calls `run(args, Supplier<TestGenerator>)` and exits with its code. When `accepted == 0` it logs ERROR `No generated tests were accepted` and returns 3. Exit codes 1 (I/O or unexpected) and 2 (configuration, e.g. `LLM_API_KEY` missing) are unchanged. The final INFO line now gives the totals.
* Tests: new `TestGeneratorRunnerTest` (local temp spec file, `FakeLlmClient`, logback `ListAppender`): no accepted block gives 3 plus the log line; one accepted block gives 0; a configuration error gives 2; a missing spec gives 1.

#### 2. The prompt lists the real framework API

* New class `FrameworkApiSummary`. `build()` uses reflection to list the public fields and public declared methods (name, parameter types, return type, `static` where it applies) of `ApiClient`, `ResponseValidator`, `TestDataFactory` and `AllureHelper`, sorted by name. The CRTP self type `T` is shown as the class name (`statusCode(int) -> ResponseValidator`), so fluent chains read correctly. It is built from the classes at run time, so it follows code changes without edits.
* Prompt: adds the summary under "Framework API", then the rule `Use only these methods. Do not invent methods. ResponseValidator is fluent: ResponseValidator.from(response).statusCode(200).hasField(...)`. "Use RestAssured 5.x for HTTP calls" became "Make HTTP calls through ApiClient (it wraps RestAssured 5.x)".
* Tests: new `FrameworkApiSummaryTest` (the summary contains `static ApiClient DEFAULT`, `get(String) -> Response`, `from(Response) -> static ResponseValidator<?>`, `hasField(String)`, `randomId()`, `step(String, Runnable)` and others; it does not contain `assertStatusCode` or `logStep`). `TestGeneratorTest` checks that the request contains the summary and the rule.

#### 3. One test class per OpenAPI tag

* New class `OpenApiTagGroups`. `byFirstTag(spec)` parses a JSON spec with Jackson and groups the paths by their first tag (the first tag of the first operation that has one; untagged paths go to `default`). Each group spec keeps every other top-level key (info, basePath, definitions, ...) and narrows `paths` and `tags` to the group. Groups keep the order they first appear in.
* TestGenerator: one request per group, containing only that group's paths, asking for exactly one class named `<Tag>ApiGeneratedTests` (`PetApiGeneratedTests`, `StoreApiGeneratedTests`, `UserApiGeneratedTests`) in one code block. Each group logs `Result for tag '<tag>': <n> block(s) accepted, <m> rejected`, and the returned `GenerationResult` is the sum. A rejected reply for a group is saved as `llm-raw-response-<tag>.txt`, so groups do not overwrite each other. Specs that are not JSON or have no paths are sent whole in one request, as before (`llm-raw-response.txt`).
* Not changed: `MAX_TOKENS` is still 8192 per request, and the class name the prompt asks for is not enforced.
* Tests (`TestGeneratorTest`, `FakeLlmClient` now records every request and can reply per request): a spec with tags pet, store and user leads to three requests, each containing its own two paths and none of the other four, asking for its own class name, and keeping `definitions`; replies of valid, valid, no code give `GenerationResult(2, 1)`, two files, and `llm-raw-response-user.txt`.
* Mutation check: with the group spec keeping all paths, `threeTags_threeRequests_eachWithOnlyItsOwnPaths` failed (`request 0 should not contain "/store/order"`). Restored afterwards.

#### Result

* On JDK 17, `./mvnw -q clean verify` passes. Shared 50 run (was 41), 0 failures. API 88 run, 0 failures, 0 skipped. No test calls the real Anthropic API.

## 2026.11.22

### Changed: AI TestGenerator max tokens is configurable, and tests per class are capped

* `MAX_TOKENS = 8192` is gone. New `BaseConfig.LLM_MAX_TOKENS` (env/property `LLM_MAX_TOKENS`, default 16000) is sent as `max_tokens` on every request. The CI `generate-tests` job passes `${{ vars.LLM_MAX_TOKENS }}` (261493c), which is an empty string when the repo variable is not set, so an empty or blank value counts as unset and gives the default.
* New `EnvConfig.getPositiveIntStrict(key, default)`: blank or missing gives the default; anything that is not a positive whole number throws `IllegalStateException("<KEY> must be a positive whole number, but was '<value>'")` when `BaseConfig` loads, so the generator stops at startup instead of quietly using the default (as `getInt` does).
* `TestGeneratorRunner` logs `Using max_tokens=<n>` and `Max tests per class: <n>` once at startup.
* New `BaseConfig.LLM_MAX_TESTS_PER_CLASS` (default 8, same rules). The prompt gains the requirement `Write at most N @Test methods. Choose the most valuable: one happy path per endpoint first, then the most important negative cases (not found, invalid input). Do not write near-duplicate tests.`
* An accepted class with more than N `@Test` methods is still written, with WARN `<Class> has <count> @Test methods, more than the cap of <N> (LLM_MAX_TESTS_PER_CLASS); written anyway`. The INFO "written" line now gives the `@Test` count.
* New constructor `TestGenerator(LlmClient, Path, JavaCompileCheck, int maxTokens, int maxTestsPerClass)`; the others read `BaseConfig`.
* `LLM_MAX_TOKENS=16000` and `LLM_MAX_TESTS_PER_CLASS=8` added to `config/default.properties` and the README config table.
* Not changed: the prompt still says "Cover: happy path, 404, 400, 401" and "boundary values for all numeric and string parameters", which pulls against the cap.
* Tests: new `EnvConfigTest` (empty `LLM_MAX_TOKENS` gives 16000; blank/missing give the default; `" 12000 "` gives 12000; `16k` throws with the message above; 0 and -3 throw). `TestGeneratorTest`: every request carries the configured max tokens (12345); the prompt contains the cap rule with the configured number (5); a class with 4 tests and a cap of 3 is written and logs exactly that WARN; a class at the cap logs no WARN. No test calls the real API.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 59 run (was 50), 0 failures. API 88 run, 0 failures, 0 skipped.

### Ran: first AI-generated PetStore tests against the live server

* Command: the pom pins `suiteXmlFiles` to `testng.xml`, so `-Dtest='com.aitesting.api.aigenerated.petstore.*'` is ignored (it ran the normal 88 tests). Used a throwaway suite listing the three generated classes, passed as `-Dtestng.suite=<path>`.
* Result: 24 tests, 12 passed, 5 failed (one of them Store `setUp`), 9 skipped (8 Store tests plus `tearDown`, skipped because `setUp` failed).
* Pet 6/8: `testGetPetById_InvalidId` expected 400, got 404; `testFindPetsByStatus_InvalidStatus` expected 400, got 200. The spec documents 400 for both operations, but the live PetStore does not return it.
* Store 0/8: `setUp` threw `ClassCastException: Integer cannot be cast to Long`. It assigned `ResponseValidator.extract("id")` (generic `<V> V`) to a `long` field; small JSON numbers come back as Integer. The test was wrong.
* User 6/8: `testLoginUser_InvalidCredentials_BadRequest` (empty password) expected 400, got 200; the spec documents 400, the live server logs anyone in. `testDeleteUser_HappyPath`: DELETE was 2xx, then a GET straight after it expected 404 and got 200, because the live server is not consistent right after a write. The test's assumption was wrong.

### Changed: AI TestGenerator prompt tightened from that run

* Removed `Cover: happy path (200/201), not found (404), bad request (400), unauthorized (401)` and `Cover boundary values for all numeric and string parameters`, which pulled against the tests-per-class cap.
* Added, as `TestGenerator.LIVE_RUN_RULES`: `Never fall back to a fixed id when setup fails. Fail in setup instead.`; `Use BaseConfig.LIVE_API_SLA_MS for live servers` (with the exact `withinSla(BaseConfig.LIVE_API_SLA_MS)` call and import); `Only assert a negative status code that the OpenAPI spec documents for that operation. Do not guess.`; read numeric ids with `response.jsonPath().getLong("id")`, not `extract(...)` into a long; do not assert that a read right after a write already shows the change.
* Known gap: 3 of the 5 failures were status codes the spec does document (400) that the live PetStore does not return, so the documented-status rule does not stop them.
* Tests (`TestGeneratorTest`, fake client): each new rule is in the prompt; the per-tag prompt has every rule; neither prompt has the removed Cover lines.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 65 run (was 59), 0 failures. API 88 run, 0 failures, 0 skipped.

## 2026.11.24

### Ran: AI-generated PetStore tests with the tightened prompt (451ecf1)

* Generate: `LLM_MAX_TOKENS` unset, so the default 16000 was used (logged `Using max_tokens=16000`, `Max tests per class: 8`). Same command as last time: `mvn exec:java -pl shared -Dexec.classpathScope=compile -Dexec.mainClass=com.aitesting.shared.ai.TestGeneratorRunner -Dexec.args="https://petstore.swagger.io/v2/swagger.json petstore"` with `LLM_MODEL=claude-sonnet-4-6`, after `install -pl shared -am -DskipTests`. Result: 3 accepted, 0 rejected, 8 `@Test` methods per class, no cap WARN.
* Run: throwaway suite listing the three classes, `./mvnw -pl api -am test -Dtestng.suite=<path>`, live PetStore, JDK 17. No Surefire reruns were reported.
* Result: 24 tests, 18 passed, 6 failed, 0 skipped. All three `@BeforeClass` setups passed.
* Pet 5/8:
  * `testFindPetsByStatus_invalidStatus`: expected 400, got 200. Category B (spec documents 400).
  * `testGetPetById_notFound`: expected 404, got 200. Category A. It uses the fixed `TestDataFactory.nonExistentId()` (999999999), which exists on the public PetStore (a direct GET returns 200). Same bug fixed by hand on 2026.11.19.
  * `testUpdatePetWithForm_happyPath`: expected 2xx, got 415. Category A. The operation consumes `application/x-www-form-urlencoded`, but the test posts a Map, which `ApiClient` sends as JSON.
* Store 6/8:
  * `placeOrder_withEmptyBody_shouldReturn400`: expected 400, got 200. Category B (spec documents 400 Invalid Order).
  * `getOrderById_withInvalidId_shouldReturn400` (id 0): expected 400, got 404. Category B (spec documents 400 Invalid ID supplied).
* User 7/8:
  * `testLoginUser_invalidCredentials_returns400` (empty username and password): expected 400, got 200. Category B, same as last run.
* Categories: A (test bug) 2, B (live PetStore breaks its own spec) 4, C (timing or flake) 0.
* Pass rate: 18/24 = 75% (last run 12/24 = 50%). Correct rate, (passed + B) / total: 22/24 = 92% (last run (12 + 3) / 24 = 62.5%; last run's 5 failures were 3 B, 1 A (Store `setUp` ClassCastException, which also caused the 9 skips) and 1 C (read right after delete)).

### Checked: the generated files

* Fixed ids: no setup falls back to a fixed id (every `@BeforeClass` asserts and fails instead). Fixed ids are still used as "not found" ids: `PetApiGeneratedTests.testGetPetById_notFound` and `StoreApiGeneratedTests.deleteOrder_withNonExistentId_shouldReturn404` use `TestDataFactory.nonExistentId()` (999999999); `StoreApiGeneratedTests.getOrderById_withNonExistentId_shouldReturn404` hardcodes `9L` (and computes `nonExistentId()` without using it). The Pet one failed this run; the two Store ones passed but can fail whenever someone creates those ids.
* More than one status accepted: `StoreApiGeneratedTests.getOrderById_withNonExistentId_shouldReturn404` asserts `status == 404 || status == 400`, then `is4xx()`. `UserApiGeneratedTests.testLogoutUser_happyPath` asserts only `is2xx()` on a GET. `getInventory_*` and `getOrderById_withValidId_*` call `is2xx()` on a GET after `statusCode(200)`, which is redundant, not wider. Non-GET happy paths (POST, PUT, DELETE in all three classes, plus the Pet delete test's and User `setUpUser`'s `>= 200 && < 300` checks) assert 2xx only.
* Tests with no assertion: none. Every `@Test` method asserts a status. Only the `@AfterClass` cleanups assert nothing, by design.
* Also seen: the classes share state through `@BeforeClass` fields and use `priority` and `dependsOnMethods` (Pet 2, Store 2 plus `priority` on all 8, User `priority` on all 8). The hand-written classes dropped both on 2026.11.18 to 2026.11.20. The prompt does not forbid them.
* Generated files: not edited, not committed (`**/aigenerated/` is gitignored).

## 2026.11.25

### Changed: AI TestGenerator rejects order dependence, fixed ids and multi-status asserts

* Four prompt rules added to `TestGenerator.LIVE_RUN_RULES`, from the 2026.11.24 run:
  * `For a not-found test, create the resource, delete it, then GET it and assert 404. Never use TestDataFactory.nonExistentId() or a hardcoded id.`
  * `Assert exactly one status code per response. Never use || between status codes.`
  * `Do not use priority or dependsOnMethods. Each test creates its own data.`
  * `If an operation consumes application/x-www-form-urlencoded, send it with ApiClient.given().contentType(...).formParams(...).`
* Output checks: after the package, `@Test` and class-name checks and before compiling, `TestGenerator.forbiddenPatternReason` rejects a block that:
  * contains `nonExistentId(`: `uses nonExistentId() (a fixed id that may exist on the server)`
  * matches `\bdependsOnMethods\b` or `\bpriority\s*=`: `uses dependsOnMethods (tests must not depend on order)` / `uses priority = (tests must not depend on order)`
  * compares a status code next to `||`, on either side (`== 404 ||`, `|| status == 400`, also `!=`): `accepts more than one status code ('<match>')`
  * The block is skipped and counted as rejected, with WARN `Skipped code block <n> for <label>: <reason>`, like the other checks.
* Known limits: the checks are plain text. A comment that mentions `nonExistentId(` is rejected too, and a hardcoded not-found id (for example `9L`) is not detected; only the prompt forbids it. Status checks written as `is4xx()` are not counted as multi-status.
* Tests (`TestGeneratorTest`, fake client, no real API): the prompt contains the four rules (and `taggedPrompt_containsAllRules` covers them through `LIVE_RUN_RULES`); one rejection test per check, each asserting no file was written and the exact WARN line; `s == null || n == 2` is still accepted.
* Mutation checks, one at a time and restored afterwards: with the `nonExistentId(` check disabled only `nonExistentId_isRejected` failed; with the order check disabled only `orderDependence_isRejected` failed; with the `||` check disabled only `multiStatusAssert_isRejected` failed; with `FORM_PARAMS_RULE` taken out of `LIVE_RUN_RULES` `prompt_containsSecondRunRules` failed.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run (was 65), 0 failures. API 88 run, 0 failures, 0 skipped.

### Ran: AI-generated PetStore tests with the output checks (3ed8ec7)

* Generate: same command as 2026.11.24 (`install -pl shared -am -DskipTests`, then `mvn exec:java -pl shared -Dexec.classpathScope=compile -Dexec.mainClass=com.aitesting.shared.ai.TestGeneratorRunner -Dexec.args="https://petstore.swagger.io/v2/swagger.json petstore"`, `LLM_MODEL=claude-sonnet-4-6`). One difference: `LLM_MAX_TOKENS=12000` was set in the shell, so it logged `Using max_tokens=12000` (last run 16000). No reply hit `max_tokens`. `Max tests per class: 8`.
* Generation result: 3 accepted, 0 rejected, 8 `@Test` methods per class, no cap WARN. No class was rejected by the new checks.
* Run: throwaway suite listing the three classes, `./mvnw -pl api -am test -Dtestng.suite=<path>`, live PetStore, JDK 17. No Surefire reruns were reported.
* Result: 24 tests, 21 passed, 3 failed, 0 skipped. All `@BeforeClass` setups passed.
* Pet 8/8. `testUpdatePetWithForm_happyPath` now sends `contentType("application/x-www-form-urlencoded").formParams(...)` and passes (was 415). `testGetPetById_notFound_afterDelete` creates, deletes, then asserts 404, and passes (was the fixed-id failure).
* Store 6/8:
  * `testGetOrderByIdInvalidIdReturns400` (id 0): expected 400, got 404. Category B (spec documents 400 Invalid ID supplied). Same as last run.
  * `testPlaceOrderInvalidBodyReturns400` (quantity -999, status `INVALID_STATUS`): expected 400, got 200. Category B (spec documents 400 Invalid Order). Same as last run.
* User 7/8:
  * `testLoginUser_emptyPassword_returns400`: expected 400, got 200. Category B, same as the last two runs.
* Categories: A (test bug) 0, B (live PetStore breaks its own spec) 3, C (timing or flake) 0.
* Pass rate: 21/24 = 87.5% (last run 18/24 = 75%, first run 12/24 = 50%). Correct rate, (passed + B) / total: 24/24 = 100% (last run 22/24 = 92%, first run 62.5%).

| Run | Passed | Failed | Skipped | A | B | C | Pass rate | Correct rate |
|---|---|---|---|---|---|---|---|---|
| 2026.11.22 | 12 | 5 | 9 | 1 | 3 | 1 | 50% | 62.5% |
| 2026.11.24 | 18 | 6 | 0 | 2 | 4 | 0 | 75% | 92% |
| 2026.11.25 | 21 | 3 | 0 | 0 | 3 | 0 | 87.5% | 100% |

### Checked: the generated files

* Fixed ids: none used for not-found. No `nonExistentId()` anywhere. All four not-found tests create their own resource and delete it first: `PetApiGeneratedTests.testGetPetById_notFound_afterDelete` and `UserApiGeneratedTests.testGetUser_afterDelete_returns404` GET after delete; `StoreApiGeneratedTests.testGetOrderByIdNotFoundReturns404` GETs after delete; `testDeleteOrderNotFoundReturns404` deletes twice. The only literal id is `0L` in `testGetOrderByIdInvalidIdReturns400`, which is an invalid-id test, not a not-found test. No setup falls back to a fixed id. Pet's `@BeforeClass` seed pet is used only by its own `@AfterClass` cleanup.
* More than one status accepted: no `||` between status codes. Every GET asserts one exact code. `is2xx()` appears only on writes (Pet DELETE; Store DELETE; User POST, PUT, DELETE, POST createWithList). Setup steps inside tests check `>= 200 && < 300` (Pet and Store deletes before a not-found check) or `< 300` (User creates and deletes), which is a 2xx-only check on a write.
* Tests with no assertion: none. All 24 `@Test` methods assert a status. Only the `@BeforeClass` / `@AfterClass` methods in Store and User assert nothing (they only log notes), and Pet's `@AfterClass` cleanup is best effort.
* Order dependence: no `priority` or `dependsOnMethods` in any class (last run: Pet 2, Store 2 plus `priority` on all 8, User `priority` on all 8). There are no shared test-data fields between tests.
* Generated files: not edited, not committed (`**/aigenerated/` is gitignored).

## 2026.11.26

### Upgraded: RestAssured 5.4.0 to 6.3.0

* Change: in the root `pom.xml`, `restassured.version` and `json-schema-validator.version` both go from 5.4.0 to 6.3.0, in one commit on `deps/rest-assured-6`. This replaces Dependabot #7 (json-schema-validator) and #8 (rest-assured), which each bumped only one of the two.
* Resolved: `dependency:tree` shows `rest-assured`, `json-path`, `xml-path`, `rest-assured-common` and `json-schema-validator` all at 6.3.0.
* Code changes: none. Everything compiled and passed with no fixes, so no RestAssured 6 behavior change affected this project.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run, 0 failures, 0 skipped. API 88 run, 0 failures, 0 skipped.
* Live suite (`-Dtestng.suite=src/test/resources/testng-live.xml`, live HAPI FHIR): 15 run, 0 failures, 0 skipped.

### Upgraded: Dependabot maven-minor-patch group (#10), except Surefire

* Change: applied all 14 updates from Dependabot #10 in #12 (branch `deps/maven-minor-patch`): Maven wrapper 3.9.14 to 3.10.2, Playwright 1.44.0 to 1.65.1, Selenium 4.52.0 to 4.54.0, TestNG 7.9.0 to 7.12.0, Mockito 5.11.0 to 5.24.0, Jackson 2.17.0 to 2.23.0, SLF4J 2.0.13 to 2.0.20, Logback 1.5.6 to 1.6.8, Lombok 1.18.32 to 1.18.48, maven-compiler-plugin 3.13.0 to 3.16.0, exec-maven-plugin 3.3.0 to 3.7.0, surefire-testng 3.2.5 to 3.5.6. The one exception: `maven-surefire-plugin` goes from 3.2.5 to 3.5.6 (the latest 3.5.x), not 3.6.1, in `pom.xml`, `api/pom.xml` and `shared/pom.xml`.
* Why: #10 failed because Surefire 3.6.0+ runs TestNG tests on the JUnit Platform, which can't read TestNG suite XML files. `testng.xml` and `testng-live.xml` depend on `suiteXmlFiles`.
* Dependabot: `.github/dependabot.yml` now ignores `org.apache.maven.plugins:maven-surefire-plugin` versions `[3.6.0,)`.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run, 0 failures, 0 skipped. API 88 run, 0 failures, 0 skipped.
* Live suite (`-Dtestng.suite=src/test/resources/testng-live.xml`): 15 run, 0 failures, 0 skipped.
* UI spot checks: `PetStoreSeleniumTests#swaggerUI_loads_successfully` (Selenium) and `PetStoreUITests#swaggerUI_loads_successfully` (Playwright) both pass.
* Report note: with Surefire 3.5.6, the `@Nested` classes of `AsyncApiClientTest` go into one report file. Its console line says "Tests run: 0" and its XML says `tests="27"`, but all 28 cases run and the module total is still 70.
* CI: the first run of Live FHIR Tests failed to resolve `maven-install-plugin:3.2.0` from Central (no 429 in the log; the artifact is on Central). It passed on one rerun. #12 merged; #10 closed with a comment pointing to #12.
* Future task: migrate `testng.xml` / `testng-live.xml` to TestNG groups so Surefire 3.6+ can be used, then remove the Dependabot ignore.

### Changed: Dependabot no longer opens major-version PRs (Maven)

* Change: `.github/dependabot.yml` (maven ecosystem) now has an ignore rule for `dependency-name: "*"` with `update-types: ["version-update:semver-major"]`, commented "Major upgrades are planned by hand, one per branch." The Surefire `[3.6.0,)` ignore and the `maven-minor-patch` group are unchanged. GitHub Actions updates are not affected.
* Closed Dependabot PRs: #16 (WireMock 3), #15 (OkHttp 5), #14 (allure-maven 3), #13 (JUnit 6), #9 (Allure 3). Dependabot closed all five itself ("no longer being updated by Dependabot") as soon as the ignore rule reached `main`. Each one, plus #6 (allure-maven 3.1.0, closed earlier, superseded by #14), then got the comment "Closing: major upgrades are planned by hand. Tracked in the plan."

### Planned: major upgrades, one per branch

| Upgrade | From | To | Replaces | Notes |
|---|---|---|---|---|
| Allure (libraries) | `allure.version` 2.27.0 | 3.x | #9 | Do together with the allure-maven upgrade. |
| allure-maven plugin | `io.qameta.allure:allure-maven` 2.12.0 | 3.x | #14, #6 | Do together with the Allure libraries upgrade. |
| Surefire | `maven-surefire-plugin` 3.5.6 | 3.6+ | — | Blocked: migrate `testng.xml` / `testng-live.xml` to TestNG groups first. |

Done: WireMock 2.35.2 to 3.13.2 (2026.11.28, branch `deps/wiremock-3`). Removed from this table; see "Upgraded: WireMock 2.35.2 to 3.13.2" below.

Done: JUnit 5.10.2 to 6.1.3 (2026.11.29, branch `deps/junit-6`). Removed from this table; see "Upgraded: JUnit 5.10.2 to 6.1.3" below.

Done: OkHttp 4.12.0 to 5.5.1 (2026.11.29, branch `deps/okhttp-5`). Removed from this table; see "Upgraded: OkHttp 4.12.0 to 5.5.1" below.

## 2026.11.28

### Fixed: CI resilience against Maven Central download failures

* Failure (Nov 26, main, run 45942276068, "bump actions/upload-artifact from 4 to 7 (#2)"): `Build & Run API Tests` failed at "Build shared module". `setup-java` restored the Maven cache (exact key hit), but the cache did not hold `maven-install-plugin:pom:3.2.0`, so Maven had to download it. Maven Central answered `HTTP Status: 429` (rate limited), and `allure-maven`, `maven-clean-plugin` and `maven-jar-plugin` also failed with 429 in the report step. The tests never ran.
* Second problem in the same run: "Deploy Allure report to GitHub Pages" still ran (`always()`) although `api/target/site/allure-maven-plugin/` did not exist, so a failed build could try to publish an empty report.
* Fix 1: new `.mvn/maven.config` with `-Daether.connector.http.retryHandler.count=5`, so Maven Resolver retries a failed download up to 5 times instead of the default 3. Maven reads `.mvn/maven.config` on every run from the project root, so it applies to the `mvn` calls in `ci.yml` and to `./mvnw`. Checked locally: `help:evaluate -Dexpression=aether.connector.http.retryHandler.count` prints `5` for both `mvn` (3.9.14) and `./mvnw` (3.10.2), and `null` with the file removed.
* Fix 2: the deploy step in `ci.yml` now runs only on main and only when the report exists: `github.ref == 'refs/heads/main' && always() && hashFiles('api/target/site/allure-maven-plugin/index.html') != ''`.
* Limit: retries help with short 429 or network blips. A long Central outage will still fail the build, and in that case the deploy step is now skipped.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run, 0 failures, 0 skipped. API 88 run, 0 failures, 0 skipped.

### Upgraded: WireMock 2.35.2 to 3.13.2

* Change: in `api/pom.xml`, `com.github.tomakehurst:wiremock-jre8-standalone` 2.35.2 is replaced by `org.wiremock:wiremock-standalone` 3.13.2 (test scope), on branch `deps/wiremock-3`. 3.13.2 is the latest 3.x on Maven Central. Newer versions are 4.0.0 betas only. This is the planned upgrade that replaces Dependabot #16.
* Resolved: `dependency:tree` shows `org.wiremock:wiremock-standalone:jar:3.13.2:test` and no `com.github.tomakehurst` artifact.
* Code changes: none. WireMock 3 changed the Maven coordinates (group and artifact name), but the Java packages are still `com.github.tomakehurst.wiremock.*`, so every import still works. The APIs `WireMockHelper` uses (`WireMockServer`, `wireMockConfig().port(...).notifier(...)`, the `Notifier` interface, `stubFor`, scenarios, `withFixedDelay`) are unchanged, so it compiled with no errors. `WireMockHelper` behavior is unchanged, including the fixed port 8089. A dynamic port is a separate future task.
* WireMock users: `insurance.api.QuoteTests` (12), `insurance.api.PolicyTests` (8), `insurance.api.ClaimsTests` (8), `healthcare.api.ClaimTests` (7), `healthcare.api.PriorAuthTests` (8), all through `WireMockHelper`. All 43 cases ran and passed, and the log shows "WireMock server started on port 8089" 5 times, once per class.
* Result: on JDK 17, `./mvnw clean verify` passes. Shared 70 run, 0 failures, 0 skipped. API 88 run, 0 failures, 0 skipped.
* Live suite (`-Dtestng.suite=src/test/resources/testng-live.xml`): 15 run, 0 failures, 0 skipped.
* Flake seen (not WireMock): the first local verify had 1 failure, `PetStoreSeleniumTests.getPetById_nonExistentId_shows404`. It timed out after 10s waiting for `.swagger-ui .scheme-container` on the live Swagger UI page. It passed in two isolated reruns (8/8) and in the next full verify.

## 2026.11.29

### Upgraded: JUnit 5.10.2 to 6.1.3

* Change: in the root `pom.xml`, the property `junit5.version` is renamed to `junit.version` and set to 6.1.3, on branch `deps/junit-6`. 6.1.3 is the latest 6.x release on Maven Central (6.2.0-M1 is a milestone). This is the planned upgrade that replaces Dependabot #13.
* Change: the managed `org.junit.jupiter:junit-jupiter` entry is replaced by an import of `org.junit:junit-bom` 6.1.3. The BOM puts every JUnit artifact on one version, including the `junit-jupiter-api` that `mockito-junit-jupiter` 5.24.0 brings in. `shared/pom.xml` and `api/pom.xml` still declare `junit-jupiter` with no version, so they did not change.
* Resolved: `dependency:tree` shows `junit-jupiter`, `junit-jupiter-api`, `junit-jupiter-params`, `junit-jupiter-engine`, `junit-platform-commons` and `junit-platform-engine` all at 6.1.3, with `opentest4j` 1.3.0. `mockito-core` and `mockito-junit-jupiter` stay at 5.24.0 and work with JUnit 6 (all `@ExtendWith(MockitoExtension.class)` tests pass).
* Surefire 3.5.6: runs JUnit 6 tests with no config change. It downloads `junit-platform-launcher` 6.1.3 itself, matching the engine version.
* Code changes: none. No test used an API that JUnit 6 removed.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run, 0 failures, 0 skipped (Surefire module total). API 88 run, 0 failures, 0 skipped.
* Report note: the `@Nested` quirk is unchanged. The `AsyncApiClient` console line says "Tests run: 0" and `TEST-...AsyncApiClientTest.xml` says `tests="27"` but holds 28 `<testcase>` elements. The module total is still 70.

### Upgraded: OkHttp 4.12.0 to 5.5.1

* Change: in the root `pom.xml`, `okhttp.version` goes from 4.12.0 to 5.5.1, and the artifact changes from `com.squareup.okhttp3:okhttp` to `com.squareup.okhttp3:okhttp-jvm` in the root `pom.xml` and `shared/pom.xml`, on branch `deps/okhttp-5`. 5.5.1 is the latest 5.x on Maven Central. This is the planned upgrade that replaces Dependabot #15.
* Why `okhttp-jvm`: OkHttp 5 is Kotlin Multiplatform. The plain `okhttp` 5.5.1 jar has no classes. Gradle reads the `.module` metadata and switches to `okhttp-jvm` by itself, but Maven ignores that metadata. Checked: with `okhttp` 5.5.1, `shared` fails to compile with "package okhttp3 does not exist". `okhttp-jvm` 5.5.1 holds the 385 classes, including `okhttp3.OkHttpClient`.
* Code changes: none. After the artifact change, `AnthropicLlmClient` (the only OkHttp user) compiled with no errors and no OkHttp deprecation warnings. The calls it makes (`OkHttpClient.Builder` timeouts, `Request.Builder`, `MediaType.get(String)`, `RequestBody.create(String, MediaType)`, `response.body().string()`) still work the same way from Java in 5.x.
* Resolved: `dependency:tree -Dverbose` shows `okhttp-jvm` 5.5.1, `okio-jvm` 3.18.1 and `kotlin-stdlib` 2.1.21 (was `okio` 3.6.0 and `kotlin-stdlib-jdk8` 1.8.21). Only OkHttp and Okio use `kotlin-stdlib`, and both ask for 2.1.21, so there is no version conflict. No other module brings in Kotlin, OkHttp or Okio.
* Request check, no real API call: a scratch program called `AnthropicLlmClient.complete(...)` with `LLM_API_URL` pointing to a local stub server on 127.0.0.1 and a dummy `LLM_API_KEY`. The request the stub recorded (method, path, `x-api-key`, `anthropic-version`, `content-type`, `content-length`, JSON body with `model`, `max_tokens`, `system`, `messages`) is identical under 4.12.0 and 5.5.1, and the client parsed the stub's reply into the same `LlmResponse` (text, `stop_reason`, token counts). The scratch files are not committed.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run, 0 failures, 0 skipped. API 88 run, 0 failures, 0 skipped. The `TestGenerator` unit tests use `FakeLlmClient`, so they do not touch OkHttp.

## 2026.11.30

### Changed: api module selects tests by TestNG groups, not suite XML files

* Change: on branch `test/testng-groups`, `api/pom.xml` drops `suiteXmlFiles` and the `testng.suite` property. Surefire now finds every test class itself and filters by group: properties `groups` (empty) and `excludedGroups` (`live`) feed Surefire's `<groups>`/`<excludedGroups>`. `**/aigenerated/**` is excluded, so locally generated tests (gitignored) never run in the gate. `testng.xml` and `testng-live.xml` are deleted. New test classes now run without being registered anywhere.
* Live suite: `-Dgroups=live -DexcludedGroups=` (the empty value clears the default exclusion). `ci.yml` `live-fhir-tests` uses this instead of `-Dtestng.suite=...`. Comments updated in `ci.yml`, `api/pom.xml`, README, `PatientTests` and `EncounterTests`.
* Parallelism: not set (classes run one at a time), on purpose. The plan said `parallel=classes`, `threadCount=3` "same as testng.xml today", but `testng.xml` put each class in its own `<test>`, and TestNG's `parallel="classes"` only runs classes in parallel inside one `<test>`. So the old gate ran classes one after another (baseline log threads are all `TestNG-test-<name>-1`, gate time 78s). With Surefire `parallel=classes threadCount=3` the classes really did run 3 at a time (threads `Surefire test-1..3`, 30s). It passed once, but it is unsafe: `WireMockHelper` holds one static server on port 8089 for 5 classes, with no locking, and each class calls `reset()` in `@BeforeMethod` (clears every stub) and `stop()` in `@AfterClass`. Concurrent classes can wipe or stop each other's stubs. Left sequential to match today; making `WireMockHelper` thread-safe is a separate task.
* Classes: the 12 classes in `testng.xml` are exactly the 12 non-generated test classes in `api/src/test/java`, so no class starts or stops running. The 3 local `aigenerated` classes are excluded. Helper classes (`*Factory`, `*Validator`, pages) don't match Surefire's default includes.
* Baseline (main, JDK 17): first `./mvnw clean verify` had 1 failure, `PetStoreSeleniumTests.getPetById_validId_showsResponse` (timed out waiting for `.live-responses-table` on the live Swagger UI, failed its rerun too). Not config related; the second run was 88/88 pass and was used as the baseline. Live suite: 15/15 pass.
* Proof: compared class + method + result from the Surefire XML reports. Gate: 88 methods, identical names and results to baseline. Live: 15 methods, identical. WireMock started 5 times (once per class) and gate time 81s, both as before.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run, 0 failures. API 88 run, 0 failures, 0 skipped. Live (`-Dgroups=live -DexcludedGroups=`): 15 run, 0 failures, 0 skipped.

### Tried and reverted: maven-surefire-plugin 3.6.1

* Tried: 3.6.1 in `pom.xml`, `shared/pom.xml` and `api/pom.xml`, with groups. `surefire-testng` has no 3.6.x release, so the provider dependency was removed; Surefire then picked `JUnitPlatformProvider` and ran TestNG through the JUnit Platform. Shared module still ran 70/70.
* Why reverted (method lists did not match):
  * Live job (`-Dgroups=live -DexcludedGroups=`) ran 105 tests: the gate's 88 plus the 15 live ones. `groups` was not applied.
  * Gate: `insurance.api.PolicyTests` and `ClaimsTests` got an extra `initializationError` (`FatalStartupException: Failed to bind to /0.0.0.0:8089`), then failed with "Connect to http://localhost:8080 failed". 12 failures. The JUnit Platform run used 3 threads, which hits the `WireMockHelper` race above.
  * Parameterized names change from `createQuote_validDeductibles[250](1)` to `createQuote_validDeductibles(int)[0]` (also `PetTests.findByStatus_validStatus`), which would break history in reports.
* Action: back to 3.5.6 everywhere with `surefire-testng` 3.5.6. The Dependabot ignore for `maven-surefire-plugin` `[3.6.0,)` stays; its comment now gives these reasons.
* Next, before trying 3.6 again: make `WireMockHelper` safe for concurrent classes (or give each class its own port), and find how the JUnit Platform TestNG engine takes group filters (likely `groups` → tags).

### Upgraded: maven-minor-patch group, with a separate Allure report version

* Change: on branch `deps/maven-minor-patch-allure`, applied Dependabot #23 (`mockito.version` 5.24.0 to 5.25.0, `allure.version` 2.27.0 to 2.35.6, `allure-maven` 2.12.0 to 2.18.0). This PR replaces #23.
* Failure in #23: CI step "Generate Allure report" failed because `allure-maven` tried to download `io.qameta.allure:allure-commandline:zip:2.35.6`, which is not on Maven Central.
* Cause: `api/pom.xml` set `<reportVersion>${allure.version}</reportVersion>`, so one property drove both the Allure Java libraries (`allure-testng`, `allure-rest-assured`) and the report tool (`allure-commandline`). They are released separately and their versions do not line up.
* Checked Maven Central (`allure-commandline/maven-metadata.xml`): versions run up to 2.46.2 (latest and release). There is no 2.35.6 (zip returns 404); the nearest are 2.35.1 and 2.36.0. The 2.46.2 zip returns 200.
* Fix: new root property `allure.report.version` = 2.46.2, used by `<reportVersion>` in `api/pom.xml`. A pom comment explains why it differs from `allure.version`.
* Dependabot: `allure.report.version` is only plugin configuration, not a dependency, so Dependabot does not track it and an ignore rule would do nothing. Added a comment in `.github/dependabot.yml` instead, saying to bump it by hand to a version that exists on Maven Central.
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run, 0 failures, 0 skipped. API 88 run, 0 failures, 0 skipped. `./mvnw allure:report -pl api` downloaded allure-commandline 2.46.2 and created `api/target/site/allure-maven-plugin/index.html` (88 tests in the summary).

### Added: SauceDemo end-to-end UI suite in Selenium and Playwright

* Change: on branch `test/saucedemo-e2e`, the same 6 scenarios against https://www.saucedemo.com (a public shop built for automation practice) in both tools. Package `com.aitesting.saucedemo`: `SauceDemo` (URL, users, `$` parsing), page objects `selenium/pages/` (`LoginPageSelenium` ... `CheckoutCompletePageSelenium`, base `SauceSeleniumPage` extends `SeleniumBasePage`) and `playwright/pages/` (`LoginPage`, `InventoryPage`, `CartPage`, `CheckoutInfoPage`, `CheckoutOverviewPage`, `CheckoutCompletePage`, base `SaucePlaywrightPage` extends `BasePage`), tests `ui/SauceDemoSeleniumTests` and `ui/SauceDemoPlaywrightTests`.
* Locators: `data-test` attributes only. Waits: explicit only (page title `textToBe` / `getByText(exact).waitFor()`, visibility of all items, the "Remove" button after add to cart, the sort dropdown's active label). No `Thread.sleep`, no implicit waits.
* Scenarios: standard_user sees "Products" and 6 items; locked_out_user error; wrong password error; sort low to high (parsed prices equal their ascending copy, 6 prices); add backpack + bike light (badge "2", cart lists exactly those 2 names); full checkout (item total 29.99, total = item total + tax, "Thank you for your order!"). Each test logs in by itself; no priority or dependsOnMethods. Every assertion is an `assertEquals` on one value.
* Groups: class-level `@Test(groups = "ui-live")`. `api/pom.xml` default `excludedGroups` is now `live,ui-live`, so the gate never calls saucedemo.com.
* DriverFactory: `-Dbrowser=chrome|firefox` (default chrome; anything else throws). Chrome now starts with the password manager and leak detection off (see below).
* CI: new job `saucedemo-e2e`, "SauceDemo E2E (Selenium + Playwright)", `continue-on-error: true`, `CI=true` and `HEADLESS=true`, runs `-Dgroups=ui-live -DexcludedGroups=`, uploads `api/**/target/screenshots/*.png` on failure and Surefire reports always. Screenshots land in `api/api/target/screenshots` because Surefire runs in `api/` and `UIConfig.getScreenshotDir()` is `api/target/screenshots`; the glob covers it (left `UIConfig` unchanged).
* Problems found and fixed:
  * Playwright: all page-change waits timed out. `setHasText(Pattern.compile("^" + Pattern.quote(t) + "$"))` sends `\Q...\E` to JavaScript, which has no such syntax, so it never matched. Now `locator.and(page.getByText(t, exact)).waitFor()`.
  * Selenium: checkout failed intermittently, at Continue in some runs and Finish in others. Probes showed the postal code input received `focus` but no `keydown`, and the Continue click produced no DOM event. Cause: Chrome's "Change your password" bubble (the password `secret_sauce` is in breach lists) appears at a random time after login and takes keyboard focus. Fix: Chrome prefs `credentials_enable_service=false`, `profile.password_manager_enabled=false`, `profile.password_manager_leak_detection=false` and `--disable-features=PasswordLeakDetection`. A first guess (layout shift, element stability wait) did not help and was removed. After the fix: 12/12 in 3 runs in a row with retries off.
* Proof each test can fail (one run, both classes, retries off, then restored): 12 run, 12 failures, each on its broken value. 6 to 7 items: `expected [7] but found [6]`. Locked-out `.` to `!`: `expected [...locked out!] but found [...locked out.]`. Wrong-password message plus `.`: mismatch on the trailing `.`. Sort expected in reverse: `Lists differ at element [0]: 49.99 != 7.99`. Badge "3": `expected [3] but found [2]`. Total expected = item total only: `expected [29.99] but found [32.39]`.
* Browsers (Selenium suite, local, headed): Chrome 158 6/6 (10.1s), Firefox 6/6 (21.4s). Full ui-live headless (`CI=true HEADLESS=true`): 12/12 (19.2s).
* Result: on JDK 17, `./mvnw -q clean verify` passes. Shared 70 run, 0 failures, 0 skipped. API 88 run, 0 failures, 0 skipped (unchanged; no SauceDemo class in the gate).
* Docs: README section "UI end-to-end: Selenium vs Playwright" (comparison table: waits, locators, setup, headless), suite table, structure, run commands, CI list.

## 2026.12.01

### Changed: one WireMock server per test class, safe for parallel runs

* Change: on branch `test/wiremock-per-class`, `WireMockHelper` is no longer one static server on fixed port 8089. Each test class creates its own instance with `WireMockHelper.startFor(getClass())`, which starts a `WireMockServer` on a dynamic free port. All stubbing helpers (`stubPost`, `stubGet`, `stubPatch`, `stubDelete`, `stubPolling`, `stubWithDelay`) are now instance methods that call `server.stubFor(...)` on that class's server. The static WireMock client (`WireMock.configureFor` / static `stubFor`), which is one client for the whole JVM, is no longer used. `reset()` and `stop()` only touch the owning class's server. The start and stop log lines include the port and class name.
* `ApiClientFactory`: new `forWireMock(int port)`. The old no-arg `forWireMock()` (hard-coded `http://localhost:8089`) had no callers left and is removed; its Javadoc says why. Usage examples in `ApiClient`, `AsyncApiClient` and README updated. `forCreditBureau()` and `forPaymentGateway()` still default to 8089 (env-configurable placeholders, no callers), left unchanged. `api/src/test/resources/config/insurance.properties` (`BASE_URL=http://localhost:8089`) is only loaded with `ENV=insurance` and no WireMock class reads `BASE_URL`, left unchanged.
* Test classes: `insurance.api.QuoteTests`, `PolicyTests`, `ClaimsTests`, `healthcare.api.ClaimTests`, `PriorAuthTests` start their server in `@BeforeClass`, `reset()` it in `@BeforeMethod`, `stop()` it in `@AfterClass`, and build their `ApiClient` with `forWireMock(wireMock.port())`. `api` is now an instance field (it was `static` in four classes). No test bodies or assertions changed. The stale `QuoteTests` Javadoc note about port 8089 is rewritten.
* Surefire (`api/pom.xml`): `parallel=classes`, `threadCount=3`, with a comment on why it is safe. Methods in one class still run on one thread, in order.
* Baseline (main, JDK 17, `./mvnw clean verify`): gate 88 methods, all pass. TestSuite time 80.6s, build 1:27 (88s wall). WireMock started 5 times, all on port 8089.
* Proof, gate unchanged: in all 5 runs the 88 class + method names were identical to the baseline, and all 88 results were PASS (no reruns used, no flaky entries).

  | Run | Result | TestSuite time | Build wall time | WireMock ports (Quote, healthcare Claim, PriorAuth, Policy, insurance Claims) |
  |---|---|---|---|---|
  | 1 | 88 pass, 0 fail | 30.6s | 38s | 58466, 58481, 58490, 58560, 58572 |
  | 2 | 88 pass, 0 fail | 30.3s | 37s | 58653, 58669, 58679, 58747, 58757 |
  | 3 | 88 pass, 0 fail | 37.4s | 44s | 58842, 58858, 58866, 58937, 58947 |
  | 4 | 88 pass, 0 fail | 30.8s | 38s | 59029, 59044, 59053, 59123, 59134 |
  | 5 | 88 pass, 0 fail | 31.2s | 39s | 59216, 59232, 59241, 59312, 59322 |

* Finding: in the full gate, TestNG put all 5 WireMock classes on one thread (`Surefire test-2`), one after another, while the other two threads ran PetStore API and UI classes. So the 5 gate runs prove the gate is stable with parallel classes, but not that WireMock classes are safe when they overlap. Extra proof below.
* Proof, WireMock classes overlapping: ran only the 5 WireMock classes (`-Dtest=QuoteTests,PolicyTests,ClaimsTests,ClaimTests,PriorAuthTests -DrerunFailingTestsCount=0`). The log shows 3 servers started at the same millisecond on 3 threads (QuoteTests 59363, ClaimTests 59365, PriorAuthTests 59364), then PolicyTests and ClaimsTests on new ports as threads freed up. 3 runs in a row: 43/43 pass each time.
* Control (main's static helper, same command plus `-Dparallel=classes -DthreadCount=3`, in a temporary worktree): 4 fail, 35 skipped, 8 pass, with `Failed to bind to /0.0.0.0:8089` 16 times. This is the race the refactor removes.
* Proof, a broken stub stays in its class: changed the `healthcare.api.ClaimTests.getClaim_found_returns200` stub path to `/Claim/BROKEN-ON-PURPOSE` (`PriorAuthTests` also stubs `/Claim` paths, so a shared server could hide or spread this). WireMock-only parallel run: 1 fail (that method, `Expected: <200> but: was <404>`), 42 pass. Full gate with retries off: 1 fail (same method), 87 pass. Stub restored; the final `./mvnw clean verify` matched the baseline method list and results exactly.
* Known limit: `PlaywrightFactory` is static (one Playwright, browser and page per JVM). With parallel classes, two Playwright classes in one Surefire run would share it. Today each run has at most one (gate: `PetStoreUITests`; `ui-live`: `SauceDemoPlaywrightTests`). The pom comment says to make it per-thread before adding a second.
* Result: on JDK 17, `./mvnw clean verify` passes. Shared 70 run, 0 failures. API 88 run, 0 failures, 0 skipped. Gate TestSuite time is about 31s (was 81s).

### Fixed: SauceDemo Playwright pages wait for the load event, not network idle

* Problem: all 6 `SauceDemoPlaywrightTests` failed in `setUp` with `TimeoutError: Timeout 10000ms exceeded` in `BasePage.navigate` (`page.waitForLoadState(LoadState.NETWORKIDLE)`), called from `LoginPage.open`. Seen on main's CI after #27 merged (run 46787637872, non-blocking "SauceDemo E2E" job; 6 failed, 6 skipped) and locally. The same tests passed on #27's CI about 5.5 hours earlier, and #27 did not touch SauceDemo or `BasePage`. Locally, main's code with the static `PlaywrightFactory` and only `SauceDemoPlaywrightTests` selected failed the same way. So saucedemo.com changed: it no longer reaches Playwright's network-idle state. Selenium SauceDemo tests were not affected.
* Fix: `SaucePlaywrightPage` overrides `navigate` to wait for `LoadState.LOAD`. Each page then waits for its own elements (for example `LoginPage.open` waits for the username field). `BasePage` is unchanged, so the Swagger PetStore pages keep `NETWORKIDLE`. No other SauceDemo code calls a network-idle wait.
* Proof (JDK 17): `CI=true HEADLESS=true ./mvnw clean test -pl api -am -Dgroups=ui-live -DexcludedGroups= -DrerunFailingTestsCount=0` 3 runs in a row: 12 run, 12 pass each time (6 Selenium, 6 Playwright).
* Result: `./mvnw clean verify` passes. Shared 70 run, 0 failures. API gate 88 run, 0 failures, 0 skipped.

### Changed: Swagger UI tests moved from the gate to the non-blocking UI job (needs owner decision)

* Change: on branch `test/swagger-ui-nonblocking`, `PetStoreUITests` (Playwright) and `PetStoreSeleniumTests` get class-level `@Test(groups = "ui-live")`, with a comment saying why. Both classes have only lifecycle methods and their 8 `@Test` methods as public methods, so the class-level annotation adds no new tests. The pom default `excludedGroups=live,ui-live` now keeps them out of the gate.
* Why: they drive the public Swagger UI at petstore.swagger.io, a third-party page we do not control. They have timed out waiting for page elements in otherwise green runs (2026.11.28 and 2026.11.30 entries above).
* CI: the job `saucedemo-e2e` "SauceDemo E2E (Selenium + Playwright)" is renamed to `ui-e2e` "UI E2E (non-blocking)". Its comment now lists all four `ui-live` classes. Artifacts are renamed `ui-e2e-screenshots` and `ui-e2e-results`. The command (`-Dgroups=ui-live -DexcludedGroups=`), `continue-on-error: true`, `CI`/`HEADLESS` and the screenshot glob are unchanged. The gate step keeps `CI: "true"`; only its comment changed. `main` has no branch protection, so no required check name changes.
* Gate drops from 88 to 72. Compared class + method + result with the 2026.12.01 baseline from main (88 methods, all pass). These 16 methods left the gate, and nothing was added:
  * `PetStoreSeleniumTests.findByStatus_available_showsResponse`
  * `PetStoreSeleniumTests.getPetById_nonExistentId_shows404`
  * `PetStoreSeleniumTests.getPetById_validId_showsResponse`
  * `PetStoreSeleniumTests.petSection_click_expands`
  * `PetStoreSeleniumTests.swaggerUI_allSections_visible`
  * `PetStoreSeleniumTests.swaggerUI_loadsWithinSla`
  * `PetStoreSeleniumTests.swaggerUI_loads_successfully`
  * `PetStoreSeleniumTests.swaggerUI_pageTitle_correct`
  * `PetStoreUITests.findByStatus_available_showsResponse`
  * `PetStoreUITests.getPetById_nonExistentId_shows404`
  * `PetStoreUITests.getPetById_validId_showsResponse`
  * `PetStoreUITests.petSection_click_expands`
  * `PetStoreUITests.swaggerUI_allSections_visible`
  * `PetStoreUITests.swaggerUI_loadsWithinSla`
  * `PetStoreUITests.swaggerUI_loads_successfully`
  * `PetStoreUITests.swaggerUI_pageTitle_correct`
* The other 72 gate methods have identical names and results to the baseline (72 PASS).
* ui-live (`CI=true HEADLESS=true ./mvnw clean test -pl api -am -Dgroups=ui-live -DexcludedGroups=`): 28 run, 28 pass. That is all 16 methods above plus 6 `SauceDemoSeleniumTests` and 6 `SauceDemoPlaywrightTests`. TestSuite 59.8s.
* README: headline, results table, suite table (gate 72; "UI E2E" 28 with all four classes), a "why UI tests are separate" note, run commands, and the CI list. The old "UI only" command (`-Dtest="com.aitesting.petstore.ui.*"` alone) would now select 0 tests because `ui-live` is excluded by default, so it now adds `-Dgroups=ui-live -DexcludedGroups=`.
* Interaction with #27 (`parallel=classes`): `PlaywrightFactory` was static, so `ui-live` could run its two Playwright classes (`PetStoreUITests`, `SauceDemoPlaywrightTests`) at the same time on one shared Playwright and browser. Fixed on this branch after rebasing onto #27 and #29:
  * `PlaywrightFactory` keeps `Playwright`, `Browser`, `BrowserContext` and `Page` in `ThreadLocal`s, like `DriverFactory` (Playwright objects are not thread-safe). Public methods unchanged (`start`, `newPage`, `closePage`, `stop`, `getPage`, `isRunning`). Each acts only on the calling thread's objects and clears its `ThreadLocal`s. `start()` stops any Playwright the thread already holds, and `newPage()` closes the thread's previous page and context first. `newPage()` without `start()` on that thread throws `IllegalStateException` (before: NPE). Added a private constructor (no caller used `new`). Start and stop log lines include the thread name.
  * `api/pom.xml`: the Surefire comment now describes the per-thread factory instead of warning about the static one. `threadCount` is the property `${threadCount}` (default 3, so the gate is unchanged), so `-DthreadCount=N` can override it. A literal value in the plugin config ignores `-D`.
  * CI `ui-e2e` runs with `-DthreadCount=4`. Finding: with the default 3 threads, the two Playwright classes did not overlap in 3 local runs. `SauceDemoPlaywrightTests` finished in about 3s on `test-2`, and the fourth class (`PetStoreUITests`) then ran on that freed thread. With 4 threads, all four classes start together.
  * Proof (JDK 17): `CI=true HEADLESS=true ./mvnw clean test -pl api -am -Dgroups=ui-live -DexcludedGroups= -DrerunFailingTestsCount=0 -DthreadCount=4`, 3 runs in a row, 28 run, 28 pass each time. In each run, two Playwright instances started within 0.05s of each other, on `test-2` (`SauceDemoPlaywrightTests`) and `test-4` (`PetStoreUITests`; all 16 `SwaggerHomePage` log lines are on `test-4`). The `SauceDemoPlaywrightTests` window (19:58:27-30, 19:58:59-59:01, 19:59:26-29) is inside the `PetStoreUITests` window (19:58:27-46, 19:58:58-59:16, 19:59:26-47) every time.
  * The 3-thread runs before that (also retries off): 28/28 twice, and once 27/28. The failure was `PetStoreSeleniumTests.swaggerUI_loadsWithinSla`, `Page load time 22429ms exceeded 5000ms SLA`, a slow petstore.swagger.io load. That is the kind of failure this PR moves out of the gate, and not a Playwright issue.
  * Gate: `./mvnw clean verify`, shared 70/70, API 72 run, 0 failures, 0 skipped. TestSuite 18.4s.
* Before the 3x proof, all 6 `SauceDemoPlaywrightTests` failed in `setUp` (network-idle timeout), on main too. That was fixed separately in #29 (entry above).
* Result: on JDK 17, `./mvnw clean verify` passes. Shared 70 run, 0 failures. API gate 72 run, 0 failures, 0 skipped. TestSuite 38.5s.

## 2026.12.02

### Changed: Playwright BasePage waits for LOAD, not NETWORKIDLE (tracker row 25)

* Why: Playwright's docs discourage `NETWORKIDLE` for tests, and saucedemo.com never reaches it (#29). Readiness should come from waiting for a real element.
* `BasePage.navigate()` now waits for `LoadState.LOAD`. Its Javadoc says page objects must wait for a real element after `navigate()`. The class-level doc no longer lists a `waitForLoad()` method, which never existed.
* Deleted `BasePage.waitForNetworkIdle()`. grep found no callers.
* Deleted the `navigate()` override in `SaucePlaywrightPage` (added in #29), since `BasePage` now does the same thing. Its other helpers are unchanged.
* Checked every Playwright page object. Only `SwaggerHomePage.open()` (waits for `.swagger-ui .scheme-container`) and `LoginPage.open()` (waits for the username field) call `navigate()`. The other SauceDemo pages are reached by clicks and wait for their title in `waitUntilLoaded()`. `PetEndpointPage` is only used after `SwaggerHomePage.open()`. No waits needed adding.
* Proof the element wait protects us: changed `SCHEME_CONTAINER` to `.swagger-ui .does-not-exist-xyz` and ran `PetStoreUITests` alone (retries off). All 8 tests failed in `SwaggerHomePage.open()` with `TimeoutError: Timeout 10000ms exceeded. Call log: waiting for locator(".swagger-ui .does-not-exist-xyz") to be visible`. Reverted.
* ui-live (`CI=true HEADLESS=true ./mvnw -q -pl api -am test -Dgroups=ui-live -DexcludedGroups= -DthreadCount=4`, JDK 17), 3 runs each:
  * Before (main): 28/28 in 25s, 33s, 33s.
  * After: 28/28 in 25s, 23s, 23s.
* Gate: `./mvnw -q test`, API 72 run, 0 failures, 0 skipped.
* README: no change (counts unchanged).

## 2026.12.03

### Changed: Allure Java libraries 2.35.6 to 3.1.1 (Allure 3, step 2 of 2)

* Version: `allure.version` 3.1.1, the latest allure-java 3.x on Maven Central (3.0.0, 3.0.1, 3.1.0, 3.1.1). Step 1 (the report tool, `allure.report.version` 2.46.2) is unchanged.
* Root `pom.xml`: the two managed entries (`allure-testng`, `allure-rest-assured`) are replaced by one `io.qameta.allure:allure-bom:${allure.version}` import, so every Allure library, including `allure-java-commons`, stays on one version. `shared/pom.xml` already lists them without versions.
* Requirements: Java 17+ and TestNG 7.10+. We have JDK 17 and TestNG 7.12.0.
* `Allure.addAttachment(name, type, stream, ext)` was removed. All 7 call sites now use `Allure.attachment(name, type, stream, AttachmentOptions.withFileExtension(ext))`: `AllureHelper` (3), `ScreenshotHelper` (2), `SeleniumScreenshotHelper` (2). Attachment names are unchanged. Allure 3 also shows each attachment as a step with the same name.
* REST Assured: `AllureRestAssured` now writes one "HTTP exchange" attachment per call (`*-attachment.httpexchange`, `application/vnd.allure.http+json`) instead of separate request and response HTML attachments. We never used `setRequestTemplate`/`setResponseTemplate`.
* Security (the report is public on GitHub Pages). PetTests (12 tests) run with fake values. A file count is the number of files in `api/target/allure-results` that contain the value:
  * main, 2.35.6: `BEARER_TOKEN=fake-token-abc123` in 21 of 59 attachment files (request attachments and their curl lines). `API_KEY=fake-apikey-xyz789` in 21 of 59.
  * 3.1.1 with no masking of our own: bearer token in 0 of 38 (Allure 3 redacts `Authorization` by default), but `api_key` still in 21 of 38. Allure 3 does not redact it by default.
  * 3.1.1 with this change: bearer token in 0 of 38, `api_key` in 0 of 38. Both header values show as `__ALLURE_REDACTED__` (`*****` in the report).
  * Fix: `ApiClient.allureFilter()` builds the filter with `configureHttpExchange(e -> e.redactHeaders(REDACTED_HEADERS))`, where `REDACTED_HEADERS` is `Authorization` and `api_key`. Authorization is listed too so it does not depend on the library default (`HttpExchange.Builder` has `clearRedactedHeaders()`).
  * Test: `shared` `ApiClientAllureRedactionTest` sends fake Authorization and api_key headers through `ApiClient.allureFilter()` to a JDK `HttpServer` on a loopback port, captures attachments with an in-memory `AllureResultsWriter`, and asserts neither value appears (and that both header names do, so it cannot pass on an empty attachment). Removing the `configureHttpExchange(...)` call made it fail (`api_key must be masked in Allure attachments`). Restored, it passes.
  * CI exposure: the gate passes `secrets.API_KEY` and `secrets.BEARER_TOKEN`, but neither is set as a repo secret today (`gh secret list` shows only `LLM_API_KEY`), so no real credential was published.
* History reset (one time, expected): Allure 3 gives TestNG tests new identifiers, so the History and Retries tabs and the trend graphs start again from the first report built with 3.1.1. Older history entries do not carry over.
* `allure.results.clean.*` properties were removed in 3.x. We never set them. CI starts from a clean checkout. Locally, use `./mvnw clean`.
* Dependabot: no change. The `semver-major` ignore for `*` is why it never offered 3.x (majors are done by hand, like this one). It reads `allure.version` through the BOM import, so 3.x minor and patch updates arrive in the `maven-minor-patch` group. `allure.report.version` is still plugin configuration and still bumped by hand.
* Results (JDK 17):
  * `./mvnw clean verify`: shared 71 run, 0 failures (70 plus the new redaction test). API gate 72 run, 0 failures, 0 skipped.
  * ui-live (`CI=true HEADLESS=true ./mvnw -q -pl api -am test -Dgroups=ui-live -DexcludedGroups= -DthreadCount=4`): 28 run, 28 pass. 14 `Step: ...` PNG screenshots in `api/target/allure-results`, same names as before. No failure screenshots, because nothing failed.
  * `./mvnw -pl api allure:report` (report tool 2.46.2) renders the new HTTP exchange attachment, with headers, body, status and timing.

## 2026.12.04

### Fixed: GitHub Pages did not update after PR #31 (Maven Central 429)

* Symptom: the newest `gh-pages` deploy commit was for `102fc487` (PR #30). There was no deploy for `95c69bc8` (PR #31 merge).
* Run: `AI Test Automation CI` 47286100217 (push to main, `95c69bc8`), conclusion failure.
  * Build & Run API Tests: failure. "Build shared module" failed, "Run PetStore API tests" skipped, "Generate Allure report" failed, "Upload Allure HTML report" passed (it had nothing to upload), "Deploy Allure report to GitHub Pages" skipped (its `hashFiles(.../index.html)` condition was false).
  * UI E2E (non-blocking): failure in "Build shared module". Shared unit tests and Live FHIR: passed. AI Test Generation: skipped.
  * Errors: `GET .../maven-install-plugin-3.2.0.pom failed (attempt 1 of 4) due to status 429`, then `Plugin org.apache.maven.plugins:maven-install-plugin:3.2.0 ... could not be resolved ... HTTP Status: 429`. The report step hit the same thing: `Could not transfer artifact io.qameta.allure:allure-maven:pom:2.18.0 ... HTTP Status: 429`.
* Cause: Maven Central rate limiting (HTTP 429), a temporary failure. It was not a code problem: the 2.46.2 report tool reads Allure Java 3.1.1 results without trouble.
* Action: `gh run rerun 47286100217 --failed`, once. All jobs passed, the deploy step ran, and `gh-pages` got `bbaa4d5b deploy: 95c69bc88c6db83d1234855e068604de25d11ab2`.

### Changed: Allure report tool 2.46.2 to Allure 3 (3.33.0), allure-maven 2.18.0 to 3.2.0

* Versions: `allure-maven` 3.2.0, the latest on Maven Central (published 2026-11-23). `allure.report.version` 3.33.0, the latest `allure` on npm and the latest allure-framework/allure3 GitHub release (v3.33.0, 2026-11-05). Allure Java libraries stay on 3.1.1.
* How it works: allure-maven 3.x picks the tool from `reportVersion`. 3.x runs Allure 3 (the npm package) on a Node.js it downloads itself (26.13.1 here), cached under `${project.basedir}/.allure` (`api/.allure` for `-pl api`). 2.x still runs the old allure-commandline zip. No Node install is needed locally or in CI.
* Files: root `pom.xml` (plugin version, `allure.report.version`, rewritten comment), `.gitignore` (`.allure/` and `**/.allure/` instead of only `api/.allure/`), `.github/dependabot.yml` (comment only, see below).
* Output folder: unchanged, `api/target/site/allure-maven-plugin/index.html` (log: `Generate report to .../api/target/site/allure-maven-plugin`). `ci.yml` needs no change: upload, deploy and `hashFiles` paths still match.
* No legacy files to migrate: there is no `categories.json`, `environment.properties`, `executor.json` or `allurerc.*` in the repo (log: `Can't find information about categories`).
* Real content (JDK 17): `./mvnw clean verify` passed (shared 71, API gate 72, 0 failures). `./mvnw -pl api allure:report` wrote a report whose `summary.json` says `total 72, passed 72`, and it has 72 files in `data/test-results/`, matching the gate. Opened headless with Playwright: home page "Results 72 ... Ver: 3.33.0". `PetTests.getPetById_notFound` shows its "HTTP exchange" attachments (POST /pet, headers, body, response, timing).
* Masking (screenshot: `docs/images/allure3-http-exchange-api-key-masked.png`): run with a dummy `API_KEY`, the dummy value appears in 0 files in `allure-results` and 0 files in the report. All 106 `api_key` request headers are `__ALLURE_REDACTED__`, shown as `*****` in the rendered report.
* Rollback: `./mvnw -pl api allure:report -Dallure.report.version=2.46.2` produced an Allure 2.46.2 report in the same folder (`widgets/summary.json` total 72). Note: `-Dreport.version=2.46.2` does NOT roll back here. `api/pom.xml` sets `<reportVersion>` explicitly, and explicit plugin configuration wins over that user property, so it still ran 3.33.0. Override the POM property instead.
* Dependabot: no rule change. `allure-maven` is in `pluginManagement`, so Dependabot tracks it. It never offered 3.x because of the `semver-major` ignore, and from 3.2.0 on, minor and patch releases arrive in the `maven-minor-patch` group. `allure.report.version` is still plugin configuration that Dependabot does not see, so it is bumped by hand. Only the comment was outdated ("allure-commandline zip"), so it now says what 3.x runs and where to find versions.
* CI note: the report step now downloads Node.js (nodejs.org) and the `allure` npm package (registry.npmjs.org) on every run, as well as Maven Central. A rate limit or outage there would fail "Generate Allure report" in the same way the 429 did.
* History: Allure 3 keeps trend history in `.allure/history/report/history.jsonl`. CI starts from a clean checkout, so CI reports have no history (as before).

### Cleanup: stale Dependabot branch

* `dependabot/maven/io.rest-assured-json-schema-validator-6.3.0` was left on the remote after main reached 6.3.0. It had no open PR. Deleted with `git push origin --delete`.

## 2026.12.05

### Docs: README refreshed, every number from a real run

* Why: the README is read by recruiters and hiring managers, so every claim should be true and checkable, with the best evidence near the top.
* Counts, from runs today (JDK 17, branch `docs/readme-refresh` at `2e74d60b`):
  * `./mvnw clean verify`: shared 71 run, 0 failures. API gate 72 run, 0 failures, 0 skipped. Per class (Surefire XML): PetTests 12, StoreTests 6, UserTests 11 (PetStore 29); QuoteTests 12, PolicyTests 8, ClaimsTests 8 (Insurance 28); healthcare ClaimTests 7, PriorAuthTests 8 (15).
  * Live FHIR and UI E2E, from main CI run 47397454660 (`2e74d60b`, push, 2026-12-04): live 15 run, 0 failures (PatientTests 9, EncounterTests 6); UI 28 run, 0 failures. UI per class from the source: SauceDemoSeleniumTests 6, SauceDemoPlaywrightTests 6, PetStoreUITests 8, PetStoreSeleniumTests 8.
  * All matched the expected numbers.
* Headline: "103 tests (72 CI gate + 15 live FHIR + 16 PetStore UI)" became "186 tests (71 shared unit + 72 API gate + 15 live FHIR + 28 UI)". The old headline left out the 12 SauceDemo tests and the shared unit tests.
* Test Results table: added SauceDemo Selenium (6) and SauceDemo Playwright (6) rows. Total 103 became 115 (API 87 + UI 28). The suite table gains a "Shared unit tests" row (71).
* Removed claims nobody can check: "built to FAANG-grade standards", "architect-level design patterns used at Google and Meta", "the same pattern used at Google and Meta". Each is replaced with what the code does.
* Added near the top: the live Allure 3 report link (gate results, rebuilt on every push to `main`).
* New "Engineering evidence" table (claim, proof, where) from ONCHANGE and PRs #27, #30, #31, plus `scripts/article19_proof.sh` and the `TestGenerator` checks.
* `scripts/article19_proof.sh` was run today for that row: old test against the buggy stub PASSED (missed the defect); new test against the buggy stub FAILED (`Expected: <404> but: was <200>`); both passed against the correct stub.
* "Plan: WireMock for FHIR Patient create (Option C)" now says plainly that it is not built yet.
* AI generation command: the old example read `api/src/test/resources/petstore-openapi.json`, which does not exist. It now uses the live spec URL and `-Dexec.classpathScope=compile`, like the CI `generate-tests` job. Run today with `LLM_API_KEY` unset: TestGeneratorRunner started and stopped with `Configuration error: LLM_API_KEY is not set`. No LLM call was made.
* Links: every relative link in README.md points to a file on the branch. The 8 wiki links point to pages that exist in the wiki repo (9 pages with Home).
* Not changed, for a later decision: README still calls `ApiClientFactory` "SOLID Interface Segregation" (Overview and the pattern section), while the 2026.11.17 entry changed its Javadoc to "Static Factory Methods" because ISP did not match the code.
* Follow-up (same day): README now calls `ApiClientFactory` "static factory methods" (Key capabilities, project tree, pattern section heading and intro, wiki table row), matching the 2026.11.17 Javadoc.

## 2026.12.06

### Changed: PetStore gate runs against the official Docker image (tracker row 29)

* Why: the gate should only fail for our code. PetTests, StoreTests and UserTests (29 tests) called the public `petstore.swagger.io`, a shared demo server we do not control.
* Image: `swaggerapi/petstore:1.0.9@sha256:0e1dfe750f42613c266e0edf78fa3f0247c04226fe028d5b98d21cb42eb64649` (newest release, same digest as `latest` on 2026.12.06). Docker Hub: https://hub.docker.com/r/swaggerapi/petstore
* Change (`ci.yml`): `build-and-test` starts the image as a service container (`SWAGGER_BASE_PATH=/v2`, port 8080), a step waits up to 60s for `http://localhost:8080/v2/store/inventory` and fails with a clear `::error::` if it never answers, and the gate sets `BASE_URL=http://localhost:8080/v2` (it no longer reads `vars.BASE_URL`). New job `Live PetStore (non-blocking)` (`continue-on-error: true`) runs the same 29 tests against `https://petstore.swagger.io/v2` to catch drift between the public site and the image.
* Local check: skipped. Docker is not installed on this Mac (`docker: command not found`), so the first run against the image was in CI.
* CI proof, run 47688901064 (PR #35): the runner pulled the pinned digest; the wait step logged `PetStore container is up at http://localhost:8080/v2/store/inventory after 1s`; gate 72 run, 0 failures, 0 skipped, no reruns; 52 Allure HTTP exchange files name `http://localhost:8080/v2/...` and 0 name `petstore.swagger.io`. Live PetStore job: 29 run, 0 failures.
* Fail-fast proof (local, JDK 17): `BASE_URL=http://localhost:59999/v2` (nothing listening) with `-Dtest=PetTests,StoreTests,UserTests`: 29 run, 29 failures, every one `java.net.ConnectException: Connection refused`, suite time 1.1s, no hang.
* Tests that behaved differently against the image: none. All 29 pass on both servers. No assertion was changed.

## 2026.12.07

### Merged: Dependabot PR #36 (maven-minor-patch group)

* Bumps: `allure-bom` 3.1.1 to 3.2.0, Playwright 1.65.1 to 1.65.2.
* Merged after checking the CI logs: `ApiClientAllureRedactionTest` 1/1, shared 71, gate 72, Live PetStore 29, UI E2E 28, all 0 failures.

### Docs: wiki updates

* `f3205be`: ApiClientFactory page says static factory methods (not ISP) and shows the PR #27 WireMock pattern.
* `1969038`: UI-Test-Architecture page updated to current code and published.
* README: wiki table gains the UI Test Architecture row ("Ten pages"), and the "Why UI tests are separate" paragraph links to it.

## 2026.12.08

### Docs: README "AI quality pillars" table

* Added after "Engineering evidence": a table with Evaluation, Guardrails, Observability and Orchestration, what this Java repo has for each, and a link to the matching folder in the Python repo.
* Evaluation: not built here. The 50%, 75% and 87.5% pass rates are the hand-counted runs from 2026.11.22, 2026.11.24 and 2026.11.25 (24 generated tests each).
* Guardrails: partial. `TestGenerator` output checks and the in-memory compile check, plus credential masking in the Allure report (#31). No input guard on the LLM prompt.
* Observability: not built here yet (generator run metrics are in a separate PR; this row is to be updated when that merges).
* Orchestration: not built here.
* Links checked with `gh api` against `njmarshall/ai-test-automation-python` on `main` today: `shared/evaluation` (fhir_test_evaluator.py), `shared/guardrails` (input_guard.py, output_guard.py), `shared/observability` (ai_observer.py, llm_cost.py), `shared/agent` (6 agent files) all exist.

### Added: generator run metrics (Observability)

* What: `TestGenerator` records every LLM call (`GenerationMetrics.Call`): OpenAPI tag (null when the whole spec is sent), model, input and output tokens, latency in ms, stop reason, accepted and rejected blocks, and one reason per rejection. Reason codes: `max_tokens`, `no_code_blocks`, `no_closing_fence`, `wrong_package`, `no_test_annotation`, `no_class_name`, `forbidden_pattern`, `does_not_compile`, each with the same detail text that is logged.
* Output: at the end of every run that created a generator (including exit 3, nothing accepted), `TestGeneratorRunner` writes `target/ai-generation/run-metrics.json` (per-call rows; totals for calls, tokens in and out, latency, accepted, rejected, rejections by reason) and logs a one-paragraph summary. A failed write is logged as a warning and does not change the exit code.
* Cost: no prices in code. `LlmPrices` reads `LLM_INPUT_PRICE_PER_MTOK` and `LLM_OUTPUT_PRICE_PER_MTOK` (USD per million tokens). If either is unset, blank, negative or not a number, `cost_usd` and `total_cost_usd` are `null` and the summary says `cost unknown: set LLM_*_PRICE_PER_MTOK`. Cost is computed with `BigDecimal`.
* Match with the Python repo: `shared/observability/llm_cost.py` (main, checked today) has the same rule (unknown price means `None`, never a guess). Field names match it: `input_tokens`, `output_tokens`, `cost_usd` as a decimal string, `total_calls`, `total_input_tokens`, `total_output_tokens`, `total_cost_usd`, `generated_at`, `calls`. Difference: Python keys prices by model id in a `PRICES` table; here they come from the two environment variables, so the JSON has a `pricing` block showing which prices were used.
* Tests: new `GenerationMetricsTest`, 6 tests (FakeLlmClient and a fake clock; no network, no key): totals equal the sum of the rows and agree with `GenerationResult`; a rejected reply (`nonExistentId()`) is counted under `forbidden_pattern` with its detail; cost is null and the "cost unknown" line is logged when prices are unset; cost is exact when set (3 and 15 USD/MTok: 6000 in, 9092 out gives `0.15438`); the JSON file has rows and totals; price parsing. `TestGeneratorRunnerTest` now writes its metrics to a temp folder.
* Fail proof: `totalInputTokens()` was changed to skip the first call. `GenerationMetricsTest`: 6 run, 3 failures (`totalsAddUp` expected 6000 but was 5000; `costCorrect_whenPricesSet` expected 0.15438 but was 0.15138; `runMetricsJson_hasRowsAndTotals`). Restored; 6 of 6 pass.
* CI: the `generate-tests` upload step also uploads `target/ai-generation/run-metrics.json`, and now runs with `if: always()` so the metrics are kept when no test is accepted. With two paths, files in the artifact keep their paths from the repo root (`api/src/test/java/...`, `target/ai-generation/...`). Not run in CI: the job only runs on `workflow_dispatch` and calls the paid API.
* Result (JDK 17): `./mvnw clean verify` passed. Shared 77 run (71 + 6), API gate 72 run, 0 failures, 0 skipped.
* README: one line in "AI Test Generation" about `run-metrics.json`.

## 2026.12.11

### Added: evaluation by execution for generated tests (tracker row 33, PR #40)

* Running only the generated tests: `./mvnw -pl api clean test -Dtest='com.aitesting.api.aigenerated.petstore.**' -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.test.failure.ignore=true`. Checked: `-Dtest` overrides the pom's `<exclude>**/aigenerated/**</exclude>`, so no Maven profile was needed. A plain `./mvnw test` still excludes them (gate stays 72). `maven.test.failure.ignore` keeps a failing generated test from failing the build; `clean` stops old reports being read.
* `GenerationEvaluator` (shared, `com.aitesting.shared.ai`): reads `api/target/surefire-reports/TEST-*.xml`, keeps test cases whose class is in `com.aitesting.api.aigenerated.<project>` (or a sub-package; `petstore2` does not match `petstore`), counts each case once even when it is in two report files. Per class: run, passed, failed (`<failure>`), errors (`<error>`), skipped, and per failing test the method, kind and first line of the message. Totals and `pass_rate` = passed / run as a 4-decimal `BigDecimal` string (half-up), `null` when run is 0. `run` includes skipped, as Surefire counts it. Also `evaluated_against` (`BASE_URL`) and `evaluated_at`.
* Merge: written to `target/ai-generation/run-metrics.json` under `"evaluation"`; every other key is kept and a second run replaces the block. If the file is missing, an evaluation-only file is written and a warning logged. A file that is not a JSON object is not overwritten (exit 1).
* `GenerationEvaluationRunner`: exit 0 when recorded; optional `EVAL_MIN_PASS_RATE` (0 to 1) gives exit 4 when the pass rate is below it or nothing ran; a bad value gives exit 2. No threshold in CI.
* `shared/pom.xml`: the exec plugin's `<mainClass>` moved to an `exec.mainClass` property. The plugin setting overrode `-Dexec.mainClass`, so asking for the evaluation runner started `TestGeneratorRunner` with "petstore" as the spec path (it stopped at "Spec not found" before creating a generator; no LLM call, no key set).
* CI `generate-tests` (still `workflow_dispatch` only, not triggered): the same pinned `swaggerapi/petstore:1.0.9@sha256:0e1dfe75...` service and wait step as `build-and-test`; runs the generated tests against `http://localhost:8080/v2`; records the evaluation with `if: always()`; the artifact also holds the generated tests' Surefire XML.
* Tests: new `GenerationEvaluatorTest`, 16 tests on Surefire XML fixtures in `shared/src/test/resources/surefire-fixtures` (no network): all pass; mixed failure, error and skipped (0.4000) with duplicate counted once; no matching classes gives run 0 and `pass_rate` null; other packages ignored; missing reports folder; pass-rate rounding; merge keeps the generation data, replaces on rerun, writes an evaluation-only file, refuses a non-object; runner exit codes 0, 1, 2, 4.
* Fail proof: rounding changed from `HALF_UP` to `DOWN`. 16 run, 1 failure: `passRateMath` expected `0.6667` but was `0.6666`. Restored; 16 of 16 pass.
* End-to-end proof (local, public site, no Docker on this Mac): a temporary hand-written `EvalProofTests` in `aigenerated/petstore` with 2 passing tests and 1 that expects 200 for pet 987654321987. The command above: 3 run, 1 failure, BUILD SUCCESS. The runner: 3 run, 2 passed, 1 failed (`missingPetMustFail`: "pet 987654321987 does not exist expected [200] but found [404]"), `pass_rate` "0.6667", `evaluated_against` `https://petstore.swagger.io/v2`. No `run-metrics.json` existed (no generator run), so the warning path wrote an evaluation-only file. Class deleted afterwards.
* Result (JDK 17): `./mvnw clean verify` passed. Shared 93 run (77 + 16), API gate 72 run, 0 failures, 0 skipped.
* README: Evaluation row of "AI quality pillars" is now Partial; two lines in "AI Test Generation".
* README counts: shared unit tests 71 to 93 (71 + 6 from #39 + 16 from #40), total 186 to 208 (headline, line under the suite table, Shared unit tests row).

## 2026.12.13

### Fixed: CI failing with Maven Central HTTP 429 (tracker row 35, PR #41)

* Failure: every logged failure was the "Build shared module" step (`mvn install -pl shared -am -DskipTests`) failing to download `maven-install-plugin:3.2.0` with HTTP 429. Example: run 49216236025, job 151414499074 (AI Test Generation). In that job, `exec-maven-plugin` and `maven-clean-plugin` also got a 429.
* Cache finding: all jobs share one `setup-java` Maven cache key, a hash of the `pom.xml` files. Only `shared-unit-tests` saves it, because it is the first job to finish on a new key. Run 49005201310 logs "Cache saved with the key setup-java-Linux-x64-maven-474f41cc..." there, and "Cache hit occurred on the primary key ..., not saving cache" in the other jobs. `shared-unit-tests` only runs `mvn test -pl shared`, so the cache (about 44 MB) holds shared's dependencies and plugins only. It has no `maven-install-plugin` and no api dependencies (Selenium, Playwright, WireMock, ...). Every api job downloaded those from Maven Central on every run. The cache contents cannot be listed through the GitHub API. This finding comes from the save and restore log lines, the 44 MB size and which downloads got a 429.
* Part 1, install step removed (the preferred fix): every test step already ran `mvn test -pl api -am`, which builds shared in the same reactor run, so the install step was not needed.
  * build-and-test, live-fhir-tests, live-petstore-tests, ui-e2e: only the install step was removed. Test commands are unchanged, so test selection is unchanged. Shared's unit tests are also unchanged: the gate's `-am` already ran shared's 93 JUnit tests, and `-Dgroups=...` or `-Dtest=...` already made shared run 0 in the other three jobs. `mvn allure:report -pl api` does not resolve dependencies, so it does not need an installed shared jar.
  * generate-tests: `mvn compile exec:java -pl shared` for the generator and the evaluation runner (exec:java runs from `shared/target/classes`, which the install step used to build). The generated-tests run is now `mvn -pl api -am test` with the same `-Dtest`, `failIfNoSpecifiedTests=false` and `maven.test.failure.ignore=true`; the `-Dtest` package matches no shared test, so shared runs 0. `clean` was dropped because the runner is fresh, and that also removes the `maven-clean-plugin` download.
* Part 1 was not enough. The first PR #41 run (49221263958) failed the gate: the 429 moved to the test step, on `selenium-java`, `wiremock-standalone` and `playwright` POMs. Removing the install step only moved the first download from Central to a later step.
* Part 2, cache covers every job (the fallback, made wider than the plugin alone):
  * `shared-unit-tests` gets a "Warm the Maven cache" step that runs only on a cache miss (`steps.setup-java.outputs.cache-hit != 'true'`): `mvn test -pl api -am -Dgroups=ci-cache-warmup -DexcludedGroups=` (api dependencies, compiler, the surefire JUnit and TestNG providers; 0 tests run), `mvn allure:report -pl api` (plugin, report tool and `maven-fluido-skin`), `mvn exec:help -pl shared`.
  * Cache key: `cache-dependency-path` is `**/pom.xml` plus `.github/workflows/ci.yml` in all six jobs (they must match to share a key). The workflow's commands decide what Maven downloads, so a ci.yml change makes a new key and a fresh warm-up. It also means the old shared-only cache is never restored again.
  * The other five jobs set `cache-read-only: true`. setup-java (v6, `src/cleanup-java.ts`) saves only when the job succeeds, so a warm-up that fails is not saved.
* Proof (local, JDK 17, empty `-Dmaven.repo.local`): a `test-compile` warm-up was not enough (offline runs then failed on `surefire-api` and the Allure skin). With the three warm-up commands above (349 MB repo), each job's command was run again with `mvn -o` (offline): shared 93; gate 72 then `allure:report` BUILD SUCCESS; `-Dtest=PetTests,StoreTests,UserTests` 29; `-Dgroups=live` 15 (shared 0); generator `compile exec:java` from a clean shared started (exit 2, no LLM_API_KEY, no LLM call); generated tests 24 run (shared 0); evaluation runner exit 0. Not run offline: ui-live (same surefire provider and dependencies as the gate; browsers come from Playwright and Selenium Manager, not Maven).
* Still exposed: a cache miss (any pom or ci.yml change) downloads everything once, in `shared-unit-tests`. A 429 there fails that job; nothing is saved, and rerunning the failed job retries.
* `grep "mvn install" ci.yml`: only in two comments.
* CI (PR #41 run 49222648550, all jobs passed, no 429): `shared-unit-tests` missed the new key, ran the warm-up (0 tests) and saved `setup-java-Linux-x64-maven-12ee1e0c...` (~319 MB). The other jobs restored it. Counts: shared 93, gate 72 (plus shared 93 through `-am`, as before), Live FHIR 15, Live PetStore 29, UI E2E 28. generate-tests skipped (not `workflow_dispatch`).
* generate-tests was not run in CI (it runs only on `workflow_dispatch`, which calls the paid API).

## 2026.12.18

### Changed: stronger PetStore assertions (tracker row 40)

* Framework: `ResponseValidator.fieldEquals` compares numbers by value. JsonPath returns an Integer for 445456 and a Long for larger ids, so `fieldEquals("id", 445456L)` used to fail on a matching id. Two finite Numbers are now compared as `BigDecimal` (`comparesEqualTo`; Float and Double through `toString`, so 0.1f is 0.1). Everything else, including a number against a string and a missing field, still uses exact `equals()`.
* Shared tests: 6 new in `ResponseValidatorTest` (real `JsonPath` over JSON strings): 445456L equals 445456 (and JsonPath really returns an Integer there); 445456L does not equal 445457; Integer against the Long JsonPath returns for a large id; decimals by value; strings, booleans and a number against "445456" stay exact; a missing field. Against the old `fieldEquals`, 3 of them fail (`Expected: <7L> but: was <7>`, `<1.5>` vs `<1.5F>`, 445456L vs 445456).
* `PetTests`:
  * `deletePet_notFound`: accepted 404 or 200, so it could never fail, and used `TestDataFactory.nonExistentId()`. Now creates a pet, deletes it (200), deletes it again and expects exactly 404 (same pattern as `getPetById_notFound`). Unused `TestDataFactory` import removed.
  * `getPetById_found`: `id` equals the created id, `name` "Buddy", `status` "available" (was `hasField` only).
  * `updatePet_happyPath`: after the PUT, GETs the pet and checks `id`, `name`, `status` and `photoUrls` were saved. The unused first `updatePayload` assignment was removed.
  * `findByStatus_invalidStatus`: still 200 (actual PetStore behavior), and the body must be an empty list (`listSize("$", 0)`).
  * `@Description` of `getPetById_invalidId` (404) and `findByStatus_invalidStatus` (200, empty list) now match what they assert; the "actual PetStore behavior" comments are kept.
* `StoreTests.getOrder_found`: `id` equals the placed order id, `status` "placed".
* `UserTests`:
  * `createUser_happyPath`: the public site returns `{"code":200,"type":"unknown","message":"<id>"}`, where message is the `id` from the POST payload as a string (checked with curl, id 445456 gave "445456"). Asserts `message` equals `String.valueOf(payload id)`.
  * `updateUser_happyPath`: after the PUT, GETs the user and checks `id`, `username`, `firstName`, `lastName`, `email`. This found a bug in the old test: its PUT sent a new random `id`. Public PetStore (curl, 2026.12.18) answers 200 to that PUT, but the GET by username still shows the old values, so nothing was updated and the old 200-only check hid it. The test now sends the created user's id (new `createUserRecord()` helper returns the POST payload; `createUser()` still returns the username).
* Both servers: run locally against the public site only (no Docker on this Mac). The Docker image is checked by the CI gate (see CI below). No assertion passed on one server and failed on the other.
* Local runs (public site, `-Dsurefire.rerunFailingTestsCount=0`): first 3 runs 29 run, 1 failure each (`updateUser_happyPath` id, the bug above). After the fix, 3 of 3 runs 29 run, 0 failures.
* Fail proofs (each broken once, run alone, restored):
  * `deletePet_notFound`, second delete expects 200: "Expected HTTP status 200, Expected: <200> but: was <404>".
  * `getPetById_found`, id + 1: "Expected: a value equal to <652862> but: <652861> was less than <652862>".
  * `getOrder_found`, id + 1: "Expected: a value equal to <557570> but: <557569> was less than <557570>".
  * `updatePet_happyPath`, saved name "WrongName": "Expected: "WrongName" but: was "UpdatedBuddy"".
  * `updateUser_happyPath`, saved firstName "WrongFirst": "Expected: "WrongFirst" but: was "UpdatedFirst"".
  * `createUser_happyPath`, message + "9": "Expected: "6626289" but: was "662628"".
  * `findByStatus_invalidStatus`, size 1: "Expected: a collection with size <1> but: collection size was <0>".
* Result (JDK 17): `./mvnw clean verify` passed. Shared 99 run (93 + 6), API gate 72 run, 0 failures, 0 skipped.
* README counts: shared 93 to 99, total 208 to 214.
* CI (PR #44 run 50444394402, all jobs passed): shared 99; gate (`swaggerapi/petstore:1.0.9` container, `BASE_URL` `http://localhost:8080/v2`) 72 run, 0 failures, no flaky reruns; Live PetStore (public site) 29 run, 0 failures, no flaky reruns (read from the job log, since the job is `continue-on-error`); Live FHIR and UI E2E passed. AI Test Generation skipped (not `workflow_dispatch`).

## 2026.12.19

### Docs: linked the upstream PetStore issue

* Reported the `updateUser_happyPath` bug from 2026.12.18 upstream as [swagger-petstore#263](https://github.com/swagger-api/swagger-petstore/issues/263) (a PUT with a different id returns 200 but adds a duplicate user). Linked it from the README "Engineering evidence" table and from the test comment; no code change.

## 2026.12.20

### Added: generator rejects unfilled path placeholders (tracker row 38)

* Evidence: AI run 49474656647 (attempt 2, commit a42093ba, 2026.12.18 02:45 UTC), 16 generated tests run against the PetStore container, 8 passed. Three `StoreApiGeneratedTests` methods (`getOrderById_afterDeletion_shouldReturn404`, `getOrderById_shouldReturn200ForExistingOrder`, `getOrderById_withInvalidId_shouldReturn400`) threw `java.lang.IllegalArgumentException: Invalid number of path parameters. Expected 1, was 0. Undefined path parameters are: orderId.` The class declared `ORDER_BY_ID_PATH = "/store/order/{orderId}"` and called `client.get(ORDER_BY_ID_PATH, pathParams)`; the map in `ApiClient.get(path, map)` holds query parameters, so `{orderId}` was never filled.
* Output check: after `forbiddenPatternReason` and before compiling, `TestGenerator.unfilledPathParam` rejects a block with a string literal that starts with `/`, has no whitespace and holds a `{name}` placeholder. New reason code `unfilled_path_param` (`GenerationMetrics.UNFILLED_PATH_PARAM`), detail `path literal "/store/order/{orderId}" has an unfilled {placeholder}; build the path with the real value`. Text blocks are removed before the search, so JSON in them is never matched; JSON strings such as `"{\"id\":1}"` and descriptions such as `"GET /store/order/{orderId} returns 200"` do not start with `/` and are accepted. Known limit: a block that keeps a `{placeholder}` constant and fills it with `.replace(...)` (the run's `deleteOrder` did this and passed) is rejected too; the prompt rule asks for concatenation instead.
* Prompt: `PATH_VALUE_RULE` added to `LIVE_RUN_RULES`: `Build request paths with the real value, for example "/store/order/" + orderId, never a {placeholder}. The map in ApiClient.get(path, map) holds query parameters, not path parameters.`
* Tests (`TestGeneratorTest`, fake client, no LLM call, no API key), 4 new: the prompt has the rule; the run's pattern is rejected with the reason code and detail and nothing is written; a concatenated path and `String.format("/pet/%d", id)` are accepted; JSON strings, a JSON text block containing `"/pet/{petId}"`, a description naming the path and `.replace("{orderId}", ...)` are accepted.
* Mutation check: with the `unfilledPathParam` call replaced by `null`, only `unfilledPathParam_isRejected` failed (34 run, 1 failure). Restored.
* Checked, no change: the run's `testUpdatePet_happyPath` failure (`Field 'id' Expected: <445456L> but: was <445456>`) is the number comparison fixed in PR #44. The run's commit predates #44; `ResponseValidatorTest.fieldEquals_longMatchesInteger` covers `fieldEquals("id", 445456L)` against `{"id":445456}` (and asserts JsonPath returns an Integer there).
* Not addressed here: the run's 4 status mismatches (spec status expected, PetStore returned another); see tracker row 39.
* Result (JDK 17): `./mvnw clean verify` passed. Shared 103 run (99 + 4), API gate 72 run, 0 failures, 0 skipped.
* README counts: shared 99 to 103, total 218; the output-checks row names the new check.

### Added: failure kinds in the generated-test evaluation (tracker row 39)

* Evidence: AI run 49474656647 (attempt 2, commit a42093ba): 16 run, 8 passed. The `evaluation` block kept only the first message line (`"Expected HTTP status 400"`, `"Field 'id'"`), so it did not show what was expected or returned, and every failure had `kind` `failure`: TestNG writes the 3 `IllegalArgumentException` crashes as `<failure>` too.
* `GenerationEvaluator`:
  * Message: up to 5 non-blank, stripped lines of the `message` attribute (else the element text), stopping at the first stack frame (`at ...`), joined with a newline. Was the first line only.
  * `expected` / `actual`: from Hamcrest's `Expected: x` and `but: was y` lines, else TestNG's `expected [x] but found [y]`; `Expected HTTP status N` gives `expected` when there is no `Expected:` line. `<...>` is removed, quotes are kept. Null when not present.
  * `type`: the Surefire `type` attribute, else the exception class on the first line of the text.
  * `failure_kind`: `crash` when the type is not `java.lang.AssertionError` (also when unknown), `status_mismatch` for an AssertionError whose message has "Expected HTTP status", `value_mismatch` for any other AssertionError. The `<failure>` / `<error>` element is not used for this; `kind` keeps its old meaning (the element name).
  * run-metrics.json `evaluation`: `total_crash`, `total_status_mismatch`, `total_value_mismatch` after `total_skipped`; each failure row adds `type`, `failure_kind`, `expected`, `actual`. The log summary ends with "failing by kind: ...".
  * `pass_rate` is unchanged (passed / run). No adjusted pass rate: whether a `status_mismatch` is a spec deviation of the server or a bad test stays a human decision. README Evaluation row says so.
* Re-evaluation of the real run's `TEST-TestSuite.xml` (scratch copy, no LLM call, no API key): 16 run, 8 passed, pass rate 0.5000, `total_crash` 3 (the getOrderById `IllegalArgumentException`s), `total_status_mismatch` 4 (400 vs 200, 404 vs 200, 400 vs 404, 400 vs 200), `total_value_mismatch` 1 (`445456L` vs `445456`, fixed by PR #44).
* Tests (`GenerationEvaluatorTest`, 7 new): new fixture `surefire-fixtures/failure-kinds/TEST-TestSuite.xml`, shape copied from the run (an `IllegalArgumentException` as `<failure>`, `Expected HTTP status 400 ... but: was <200>`, a `fieldEquals` mismatch) plus a made-up 7-line message; the crash, status and value cases with expected and actual; the 5-line limit; totals and key order (no `adjusted` key, pass rate 0.2000); `classify` rules; `expectedActual` parsing. The `mixed` test now expects the new fields, and the merge test checks the new JSON fields.
* Mutation check: classifying by element name (`<error>` = crash) instead of the type made `illegalArgument_isCrash` (`expected: <crash> but was: <value_mismatch>`) and `totalsPerKind` fail. Restored.
* Result (JDK 17): `./mvnw clean verify` passed. Shared 106 run (99 + 7), API gate 72 run, 0 failures, 0 skipped.
* After merging main (PR #46): `./mvnw clean verify` passed. Shared 110 run (99 + 4 + 7), API gate 72 run, 0 failures, 0 skipped.
* README counts: after merging main (PR #46), shared 103 to 110 (99 + 4 + 7), total 225 (headline, line under the suite table, Shared unit tests row). The output-checks row keeps #46's change and the Evaluation row keeps this one's.

### Added: known-issue convention and a test for swagger-petstore#263

* `shared`: new `com.aitesting.shared.testing.KnownIssue.skipIfUpstream(bugSeen, issueUrl, expected, actual, scope)`. When `bugSeen` is true it throws `org.testng.SkipException` with the reason `upstream <issueUrl>: expected <expected>, actual <actual>. Scope: <scope>`. On every call (also when the bug is not seen) it throws `IllegalArgumentException` for a null, empty, non-https or whitespace-containing `issueUrl`, or a blank `expected`, `actual` or `scope`.
* Tests (`KnownIssueTest`, JUnit 5, 14 run): exact skip message when seen; nothing when not seen; 8 bad URLs (null, empty, `http://`, no scheme, `https://` alone, blank, `ftp://`, a space) rejected with the bug seen and not seen; 4 blank values (null, empty, spaces, tab) rejected for each of expected, actual, scope.
* `UserTests.updateUser_differentId_knownIssue263` (new; `updateUser_happyPath` unchanged): creates a user, PUTs the same username with firstName `UpdatedFirst` and id = created id + 1, then GETs it. Both responses are attached to Allure. Bug signature: PUT 200 and the GET still shows the old firstName, then `KnownIssue.skipIfUpstream` with the #263 link. Otherwise it asserts PUT 400 or GET firstName `UpdatedFirst`; anything else fails.
* Public site (`BASE_URL=https://petstore.swagger.io/v2`, local run): skipped, reason `upstream https://github.com/swagger-api/swagger-petstore/issues/263: expected the update saved or a 400, actual 200 but GET shows the old firstName. Scope: swagger-petstore 1.0.9 (Docker) and the public site`.
* Mutation check: with `bugSeen` forced to false, the same run failed with `Expected PUT 400 or GET firstName 'UpdatedFirst', but PUT returned 200, GET returned 200 with firstName 'Hobert' (created firstName 'Hobert')`. Restored.
* Docker image: there is no Docker on this Mac, so the run against the pinned image is the PR's `Build & Run API Tests` CI job. PR #48, run 50744892262: the job pulled `swaggerapi/petstore:1.0.9@sha256:0e1dfe750f42613c266e0edf78fa3f0247c04226fe028d5b98d21cb42eb64649` (the `ci.yml` digest); 60 Allure attachments name `localhost:8080` and 0 name `petstore.swagger.io`. The new test was skipped with the exact reason above (Allure `statusDetails.message`).
* CI, run 50744892262 (from the job logs): Shared 124 run, 0 failures, 0 skipped; gate 73 run, 0 failures, 1 skipped; Live PetStore 30 run, 0 failures, 1 skipped; Live FHIR 15 run, 0 failures; UI E2E 28 run, 0 failures; no `Flakes` lines.
* Result (JDK 17, local): `./mvnw clean test -pl shared` 124 run (110 + 14), 0 failures, 0 skipped.
* Gate, local stand-in (`BASE_URL=https://petstore.swagger.io/v2 ./mvnw clean test -pl api -am -Dsurefire.rerunFailingTestsCount=0`): 73 run, 1 failure, 1 skipped (the new test). The failure was `StoreTests.getInventory_happyPath`, `Expected HTTP status 200 but: was <500>` from the public site; `curl` on `/v2/store/inventory` right after returned 200. Not related to this change; it is why the gate uses the Docker image.
* README: new "Known issues" section; counts shared 110 to 124, gate 72 to 73 (1 skipped by design), Live PetStore 29 to 30 (1 skipped by design), PetStore capstone 29 to 30, API total 115 to 116, total 225 to 240.

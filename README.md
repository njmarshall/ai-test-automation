# ai-test-automation

> AI-powered API test automation framework in Java, with GitHub Actions CI on every push and pull request.
> Three industry capstones · 240 tests (124 shared unit + 73 API gate + 15 live FHIR + 28 UI; 1 gate test skipped by design, see [Known issues](#known-issues)) · 0 failures in the latest main CI run · CRTP · SOLID · AsyncApiClient

[![CI](https://github.com/njmarshall/ai-test-automation/actions/workflows/ci.yml/badge.svg)](https://github.com/njmarshall/ai-test-automation/actions/workflows/ci.yml)

**Live test report:** [njmarshall.github.io/ai-test-automation/allure-report](https://njmarshall.github.io/ai-test-automation/allure-report/),
the Allure 3 report for the 73 test API gate, rebuilt on every push to `main`.

---

## Overview

Multi-industry API test automation framework (PetStore, Insurance, Healthcare FHIR R4).
Shared code lives in one `shared` library: a fluent response validator and test data
factory built on CRTP generics, one HTTP client per target server, and polling helpers
for async workflows. Each industry suite only adds its own data and checks.

**Key capabilities:**

- AI-powered test generation from OpenAPI specs via `TestGenerator`
- **CRTP** (Curiously Recurring Template Pattern) for type-safe factory and validator hierarchies
- **ApiClientFactory** with static factory methods — one method per target server (`forPrimaryApi()`, `forWireMock(port)`, `forFhirApi()`), each returning a configured `ApiClient`
- **AsyncApiClient** with `pollUntil()`, `pollUntilTerminal()`, and `pollWithBackoff()` — models real healthcare prior authorization and insurance claims adjudication workflows
- **WireMock** mock server for deterministic industry API testing (Insurance, Healthcare)
- Healthcare **FHIR R4** integration against real `hapi.fhir.org` server — HIPAA-safe synthetic data
- Parallel execution via TestNG · Allure HTML reports · GitHub Actions CI/CD

---

## Engineering evidence

Each claim below was tested by breaking something on purpose or by counting before and after.
Details are in [ONCHANGE.md](ONCHANGE.md) and the linked pull requests.

| Claim | How it is proven | Where |
|---|---|---|
| WireMock is safe for parallel test classes | Each WireMock class now starts its own server on a free port. With the 5 WireMock classes forced to overlap, the old shared server on port 8089 failed with `Failed to bind to /0.0.0.0:8089` 16 times (4 fail, 35 skipped); the new code passed 43/43 in 3 runs in a row. The gate (88 tests at the time) went from about 81s to about 30s. | [#27](https://github.com/njmarshall/ai-test-automation/pull/27), [WireMockHelper.java](api/src/test/java/com/aitesting/util/api/WireMockHelper.java) |
| Credentials never reach the public report | With fake values, the bearer token and the `api_key` were each in 21 of 59 Allure attachment files before the fix, and in 0 after. `ApiClientAllureRedactionTest` fails if the masking call is removed. | [#31](https://github.com/njmarshall/ai-test-automation/pull/31), [ApiClientAllureRedactionTest.java](shared/src/test/java/com/aitesting/shared/http/ApiClientAllureRedactionTest.java), [screenshot](docs/images/allure3-http-exchange-api-key-masked.png) |
| Playwright page waits are real | A selector was broken on purpose: all 8 Swagger UI Playwright tests failed with a clear `Timeout 10000ms exceeded ... waiting for locator(...) to be visible`. | [#30](https://github.com/njmarshall/ai-test-automation/pull/30), [BasePage.java](api/src/test/java/com/aitesting/ui/BasePage.java) |
| The PetStore gate runs against the local Docker image, not the public site | CI run 47688901064 ([#35](https://github.com/njmarshall/ai-test-automation/pull/35)): the runner pulled `swaggerapi/petstore:1.0.9@sha256:0e1dfe75…`, the wait step logged `PetStore container is up at http://localhost:8080/v2/store/inventory`, and 52 Allure HTTP exchange files name `http://localhost:8080/v2/...` while 0 name `petstore.swagger.io`. Gate 72/72; the Live PetStore job ran 29/29 against the public site. With `BASE_URL` pointed at a closed port (`localhost:59999`), all 29 PetStore tests failed in 1.1s with `java.net.ConnectException: Connection refused`, with no hang. | [ci.yml](.github/workflows/ci.yml) |
| Tests can fail when they should | A script runs the old and new versions of `PetTests#getPetById_notFound` against a local PetStore stub, once in a buggy mode (a deleted pet still returns 200) and once in a correct mode (404). It reports PASSED or FAILED only when the Surefire report shows the test really ran, and NOT VERIFIED otherwise. Run on 2026.12.05: against the buggy stub the old test PASSED (it missed the defect) and the new test FAILED (`Expected: <404> but: was <200>`); against the correct stub both passed. | [scripts/article19_proof.sh](scripts/article19_proof.sh) |
| AI generated tests are checked before they are accepted | `TestGenerator` rejects a whole reply cut off at `max_tokens`. Each class must have the exact expected package line, at least one `@Test` and a valid public class name. It is rejected if it uses `nonExistentId()`, `dependsOnMethods` or `priority =`, or accepts two status codes joined by `\|\|`. It is also rejected if a path string literal still holds a `{placeholder}`, such as `"/store/order/{orderId}"` (reason `unfilled_path_param`). It must then compile in memory against the real framework classes. Rejections are logged with the reason, and the runner exits 3 if nothing was accepted. | [TestGenerator.java](shared/src/main/java/com/aitesting/shared/ai/TestGenerator.java), [JavaCompileCheck.java](shared/src/main/java/com/aitesting/shared/ai/JavaCompileCheck.java), [TestGeneratorTest.java](shared/src/test/java/com/aitesting/shared/ai/TestGeneratorTest.java) |
| Tests catch false success: a 200 that did not do the work. | `updateUser_happyPath` reads the user back after the PUT. That exposed a public PetStore bug (a PUT with a different id returns 200 but adds a duplicate user), reproduced with a control run and reported upstream. | [swagger-petstore#263](https://github.com/swagger-api/swagger-petstore/issues/263), [#44](https://github.com/njmarshall/ai-test-automation/pull/44) |

---

## AI quality pillars

Where this Java repo stands on four parts of AI quality work. The Python port is further along; the last column links to its code.

| Pillar | In this Java repo | Where the full version lives |
|---|---|---|
| Evaluation | Partial. After generation, the accepted tests are run and their pass rate is written to run-metrics.json ([#40](https://github.com/njmarshall/ai-test-automation/pull/40)). In CI they run against the private PetStore Docker server. A pass rate alone cannot show that a test is able to fail; no mutation check yet. Each failing test is classified as `crash`, `status_mismatch` or `value_mismatch` (totals per kind); `pass_rate` stays passed / run, with no adjusted rate, because deciding which status mismatch is a server spec deviation is a human decision. | [shared/evaluation](https://github.com/njmarshall/ai-test-automation-python/tree/main/shared/evaluation) |
| Guardrails | Partial. `TestGenerator` checks each reply (cut-off replies, package line, `@Test`, banned patterns) and compiles it in memory before accepting it. Credentials are masked in the public Allure report ([#31](https://github.com/njmarshall/ai-test-automation/pull/31)). There is no input guard on the LLM prompt yet. | [shared/guardrails](https://github.com/njmarshall/ai-test-automation-python/tree/main/shared/guardrails) |
| Observability | Partial. Each AI test generation run writes `target/ai-generation/run-metrics.json`: tokens, latency, stop reason, accepted and rejected classes with a reason code, and cost when `LLM_*_PRICE_PER_MTOK` are set (#39). No trend or drift tracking across runs yet. | [shared/observability](https://github.com/njmarshall/ai-test-automation-python/tree/main/shared/observability) |
| Orchestration | Not built here. | [shared/agent](https://github.com/njmarshall/ai-test-automation-python/tree/main/shared/agent) |

Python repo: [github.com/njmarshall/ai-test-automation-python](https://github.com/njmarshall/ai-test-automation-python)

---

## Test Results

| Capstone | Tests | Status | Server |
|---|---|---|---|
| **PetStore** | 30 | ✅ Passing (1 skipped by design: [Known issues](#known-issues)) | Official PetStore Docker image in CI (gate); public site in a non-blocking drift check |
| **Insurance** | 28 | ✅ Passing | WireMock |
| **Healthcare FHIR R4** | 30 | ✅ Passing (15 WireMock in the gate, 15 live in a non-blocking job) | HAPI FHIR + WireMock |
| **PetStore UI (Playwright)** | 8 | ✅ Passing (non-blocking job) | Playwright + Chromium |
| **PetStore UI (Selenium)** | 8 | ✅ Passing (non-blocking job) | Selenium WebDriver + Chrome |
| **SauceDemo UI (Selenium)** | 6 | ✅ Passing (non-blocking job) | Selenium WebDriver + Chrome |
| **SauceDemo UI (Playwright)** | 6 | ✅ Passing (non-blocking job) | Playwright + Chromium |
| **Total** | **116** | **✅ 0 failures, 1 skipped by design** | |

The `shared` library adds 124 unit tests (JUnit 5), run in their own CI job, for 240 in all.

| Suite | Selection | Tests | Blocks the build? |
|---|---|---|---|
| **Shared unit tests** | `shared` module, JUnit 5 | 124 | Yes |
| **Default CI gate** | all test classes, `excludedGroups=live,ui-live` (pom default) | 73 (1 skipped by design) | Yes |
| **Live public FHIR** | `-Dgroups=live -DexcludedGroups=` (PatientTests, EncounterTests) | 15 | No (`continue-on-error`) |
| **Live PetStore** | `-Dtest=PetTests,StoreTests,UserTests` against `https://petstore.swagger.io/v2` (same tests the gate runs against the Docker image) | 30 (1 skipped by design) | No (`continue-on-error`) |
| **UI E2E** | `-Dgroups=ui-live -DexcludedGroups=` (SauceDemoSeleniumTests, SauceDemoPlaywrightTests, PetStoreSeleniumTests, PetStoreUITests) | 28 | No (`continue-on-error`) |

**Why the PetStore gate uses a Docker image:** the gate should only fail for our code. The PetStore API tests (now 30) used to call the public `petstore.swagger.io`, a shared demo server that anyone can write to and that can be slow or down. The gate now runs them against the official `swaggerapi/petstore` image (pinned by tag and digest) as a CI service container on `localhost:8080`. The same tests still run against the public site in the non-blocking `Live PetStore` job, so drift between the site and the image shows up there without blocking a merge.

**Why live tests are separate:** PatientTests and EncounterTests call the public
`hapi.fhir.org` server, whose latency we do not control (one CI run saw 12.5s
against an 8s SLA). Raising the SLA each time hides real regressions, so these
tests are tagged `@Test(groups = "live")` and run in their own non-blocking CI job.
The gate stays deterministic. Not built yet: a WireMock stub for FHIR Patient
create, which would let the gate cover Patient create without the public server.

**Why UI tests are separate:** every browser test (group `ui-live`) drives a
third-party page: the PetStore Swagger UI at `petstore.swagger.io` and the
SauceDemo shop. Their load times and outages are outside our control (the Swagger
UI tests have timed out waiting for page elements in otherwise green runs), so
they run in the non-blocking `UI E2E (non-blocking)` job, not the gate. See the
[UI Test Architecture](../../wiki/UI-Test-Architecture) wiki page for the layout
and the `ui-shared/` roadmap.

---

## Known issues

Some tests hit bugs in servers we do not own. The convention, in `shared` [`KnownIssue.skipIfUpstream`](shared/src/main/java/com/aitesting/shared/testing/KnownIssue.java):

* Skip only when the test has seen the exact bug signature. Otherwise the test asserts the correct behavior, and any other result fails.
* Every skip needs a cause label (`upstream`), an issue link, expected vs actual, and scope. The reason reads `upstream <issue link>: expected <expected>, actual <actual>. Scope: <scope>`; a non-https link or a blank field throws `IllegalArgumentException`, also when the bug is not seen.
* Never `@Test(enabled = false)`: a disabled test cannot show that the bug was fixed.

| Test | Issue | Bug signature | Skipped in |
|---|---|---|---|
| `UserTests.updateUser_differentId_knownIssue263` | [swagger-petstore#263](https://github.com/swagger-api/swagger-petstore/issues/263) | `PUT /user/{username}` with a different `id` in the body returns 200, but the `GET` still shows the old `firstName` | Gate and Live PetStore |

The gate uses a pinned image (`swaggerapi/petstore:1.0.9` by digest), so this skip is permanent there. The Live PetStore job runs against the public site: when the bug is fixed there, the test passes instead of skipping, which shows the fix. Skipped by design: 1 test in the gate, 1 in Live PetStore (the same test).

---

## Project Structure

```
ai-test-automation/
├── shared/                              # Reusable framework library
│   └── src/main/java/com/aitesting/shared/
│       ├── config/
│       │   ├── EnvConfig.java           # Env var + .properties loader
│       │   └── BaseConfig.java          # Typed constants (URLs, timeouts, keys)
│       ├── http/
│       │   ├── ApiClient.java           # RestAssured wrapper — instantiable
│       │   ├── ApiClientFactory.java    # Static factory methods — forPrimaryApi(), forWireMock(port), forFhirApi()
│       │   ├── AsyncApiClient.java      # Async polling — pollUntil, pollUntilTerminal, pollWithBackoff
│       │   └── AuthHelper.java          # Bearer / API key / Basic auth
│       ├── assertions/
│       │   └── ResponseValidator.java   # CRTP base — fluent chainable assertions
│       ├── dataprovider/
│       │   └── TestDataFactory.java     # CRTP base — Java Faker random data
│       ├── reporting/
│       │   └── AllureHelper.java        # Allure attachment helpers
│       └── ai/
│           └── TestGenerator.java       # LLM-powered test writer
│
├── api/                                 # Industry capstone test suites
│   └── src/
│       ├── main/java/com/aitesting/
│       │   ├── petstore/model/          # PetStore domain models
│       │   │   ├── Pet.java
│       │   │   └── Order.java
│       │   ├── insurance/model/         # Insurance domain models
│       │   │   └── InsuranceModels.java # QuoteRequest, PolicyRequest, Applicant, Vehicle
│       │   └── healthcare/model/        # Healthcare domain models
│       │       └── FhirModels.java      # Patient, Encounter, Claim, PriorAuth (FHIR R4)
│       │
│       └── test/java/com/aitesting/
│           ├── petstore/api/            # PetStore capstone (30 API + 16 UI tests)
│           │   ├── PetTests.java        # CRUD: POST/GET/PUT/DELETE /pet
│           │   ├── StoreTests.java      # Orders: POST/GET/DELETE /store/order
│           │   ├── UserTests.java       # Users: POST/GET/PUT/DELETE /user
│           │   ├── PetTestDataFactory.java    # CRTP subclass
│           │   └── PetResponseValidator.java  # CRTP subclass
│           │
│           ├── petstore/pom/           # Page Objects (Playwright)
│           │   ├── SwaggerHomePage.java
│           │   └── PetEndpointPage.java
│           │
│           ├── petstore/selenium/pages/ # Page Objects (Selenium, same locators)
│           │   ├── SwaggerHomePageSelenium.java
│           │   └── PetEndpointPageSelenium.java
│           │
│           ├── petstore/ui/            # UI tests (8 Playwright + 8 Selenium)
│           │   ├── PetStoreUITests.java
│           │   └── PetStoreSeleniumTests.java
│           │
│           ├── ui/                     # Shared Playwright utilities
│           │   ├── PlaywrightFactory.java
│           │   ├── BasePage.java
│           │   ├── UIConfig.java       # Shared by both frameworks
│           │   ├── ScreenshotHelper.java
│           │   └── selenium/           # Shared Selenium utilities
│           │       ├── DriverFactory.java          # ThreadLocal driver, -Dbrowser=chrome|firefox
│           │       ├── SeleniumBasePage.java       # Explicit waits only
│           │       └── SeleniumScreenshotHelper.java
│           │
│           ├── insurance/api/           # Insurance capstone (28 tests)
│           │   ├── QuoteTests.java      # POST/GET /quotes — standard, teen, high-risk
│           │   ├── PolicyTests.java     # POST/GET/PATCH /policies — bind, cancel
│           │   ├── ClaimsTests.java     # POST/GET/PATCH /claims — FNOL, async polling
│           │   ├── InsuranceTestDataFactory.java  # CRTP subclass
│           │   └── InsuranceResponseValidator.java # CRTP subclass
│           │
│           ├── healthcare/api/          # Healthcare FHIR R4 capstone (30 tests)
│           │   ├── PatientTests.java    # CRUD /Patient — real HAPI FHIR server
│           │   ├── EncounterTests.java  # CRUD /Encounter — real HAPI FHIR server
│           │   ├── ClaimTests.java      # POST/GET /Claim — WireMock
│           │   ├── PriorAuthTests.java  # Async polling — WireMock scenarios
│           │   ├── FhirTestDataFactory.java   # CRTP subclass — HIPAA-safe synthetic data
│           │   └── HealthResponseValidator.java # CRTP subclass
│           │
│           ├── saucedemo/               # SauceDemo E2E (group ui-live, 6 Selenium + 6 Playwright)
│           │   ├── SauceDemo.java       # URL, users, $ parsing shared by both tools
│           │   ├── selenium/pages/      # LoginPageSelenium ... CheckoutCompletePageSelenium
│           │   ├── playwright/pages/    # LoginPage ... CheckoutCompletePage
│           │   └── ui/                  # SauceDemoSeleniumTests, SauceDemoPlaywrightTests
│           │
│           └── util/api/
│               └── WireMockHelper.java  # Mock server lifecycle + stubbing
│
├── .github/workflows/
│   └── ci.yml                           # GitHub Actions CI/CD pipeline
└── pom.xml                              # Maven multi-module root
```

---

## Quick Start

### Prerequisites

- Java 17+
- Chromium (auto-installed by Playwright on first run)
- Google Chrome for Selenium (chromedriver is resolved by Selenium Manager)
- Maven 3.9+

### Run all tests

```bash
# Clone the repo
git clone https://github.com/njmarshall/ai-test-automation.git
cd ai-test-automation

# Run the default CI gate (73 tests, 1 skipped by design; live FHIR and UI excluded)
mvn clean test -pl api -am

# Run the live public FHIR suite (15 tests, hapi.fhir.org)
mvn clean test -pl api -am -Dgroups=live -DexcludedGroups=

# Generate Allure HTML report
mvn allure:report -pl api
open api/target/site/allure-maven-plugin/index.html
```

### Run a single capstone

```bash
# PetStore only
mvn test -pl api -am -Dtest="com.aitesting.petstore.api.*"

# Insurance only
mvn test -pl api -am -Dtest="com.aitesting.insurance.api.*"

# Healthcare only
mvn test -pl api -am -Dtest="com.aitesting.healthcare.api.*"

# All UI E2E tests (group ui-live, not in the gate):
# SauceDemo + PetStore Swagger UI, Selenium and Playwright
# (Selenium is headless when CI=true or HEADLESS=true)
mvn test -pl api -am -Dgroups=ui-live -DexcludedGroups=
# PetStore Swagger UI only, Playwright and Selenium side by side
HEADLESS=true mvn test -pl api -am -Dgroups=ui-live -DexcludedGroups= \
  -Dtest="com.aitesting.petstore.ui.*"
# Selenium only, on Firefox (default chrome)
mvn test -pl api -am -Dgroups=ui-live -DexcludedGroups= \
  -Dtest=SauceDemoSeleniumTests -Dbrowser=firefox
```

### Run against a different environment

```bash
BASE_URL=https://staging.myapi.com mvn test -pl api -am
```

---

## UI end-to-end: Selenium vs Playwright

`saucedemo/` runs the same 6 scenarios against [saucedemo.com](https://www.saucedemo.com)
(a public shop built for automation practice) in both tools: login and inventory
count, locked-out error, wrong-password error, price sort (checks the parsed
prices), cart with 2 items, and full checkout (total = item total + tax, then
"Thank you for your order!"). Each test logs in by itself, so they are independent.
Every assertion checks one exact value. The classes are in TestNG group `ui-live`,
which the gate excludes; CI runs them in the non-blocking
`UI E2E (non-blocking)` job.

| | Selenium (`SeleniumBasePage`) | Playwright (`BasePage`) |
|---|---|---|
| **Waits** | Explicit only: `WebDriverWait` + `ExpectedConditions` (`textToBe` on the page title, `visibilityOfAllElementsLocatedBy`). Implicit wait stays 0, no `Thread.sleep`. | Actions auto-wait for the element to be visible, enabled and stable. Page changes still wait explicitly: `locator.and(getByText(title, exact)).waitFor()`. |
| **Locators** | `By.cssSelector("[data-test='...']")`, same strings as Playwright | `page.locator("[data-test='...']")`, same strings as Selenium |
| **Setup** | `DriverFactory.create()`: a new browser process per test. `-Dbrowser=chrome\|firefox`; Selenium Manager fetches the driver. | `PlaywrightFactory`: one browser per class, a new `BrowserContext` per test. Browsers downloaded on first run. |
| **Headless** | `CI=true` or `HEADLESS=true` | `HEADLESS` (default true) |

Lessons from building it:
- **Chrome's password leak warning.** SauceDemo's password `secret_sauce` is public,
  so Chrome sometimes opens a "Change your password" bubble after login. It takes
  keyboard focus, and later `sendKeys` and clicks silently do nothing (seen as the
  postal code staying empty and Continue not moving on). `DriverFactory` turns off
  the password manager and leak check. Playwright's Chromium has them off already.
- **Playwright text filters take JavaScript regex.** Java's `Pattern.quote` emits
  `\Q...\E`, which JavaScript doesn't support, so `setHasText(Pattern.compile("^" +
  Pattern.quote(t) + "$"))` never matched. Use `getByText(t, exact)` instead.

---

## Configuration

All settings are controlled by environment variables (highest priority) or
`config/default.properties` (fallback). Never hard-code secrets.

| Variable | Default | Description |
|---|---|---|
| `BASE_URL` | `https://petstore.swagger.io/v2` | Primary API base URL (the CI gate sets `http://localhost:8080/v2`, the PetStore service container) |
| `REQUEST_TIMEOUT_MS` | `10000` | HTTP timeout in ms |
| `RESPONSE_TIME_SLA_MS` | `3000` | Max acceptable response time |
| `API_KEY` | *(blank)* | API key header value |
| `BEARER_TOKEN` | *(blank)* | OAuth bearer token |
| `LOG_ALL_REQUESTS` | `false` | Log full req/resp to console |
| `LLM_API_KEY` | *(blank)* | Key for AI test generator |
| `LLM_MODEL` | `claude-sonnet-4-20250514` | LLM model |
| `LLM_MAX_TOKENS` | `16000` | `max_tokens` per generator request (one per OpenAPI tag). Blank = default; not a number = fails at startup |
| `LLM_MAX_TESTS_PER_CLASS` | `8` | Most `@Test` methods the generator asks for per class; a class over the cap is still written, with a WARN |
| `FHIR_BASE_URL` | `https://hapi.fhir.org/baseR4` | FHIR R4 server URL |

---

## Architecture — Design Patterns

### CRTP — Curiously Recurring Template Pattern

Both `TestDataFactory` and `ResponseValidator` use CRTP for type-safe
inheritance: each base class takes its own subclass as a type parameter. Every method returns
the concrete subclass type, enabling full fluent chaining across the hierarchy.

Adding a method to the base class instantly propagates to ALL capstone
subclasses with zero code changes — eliminating the N-file delegation
maintenance burden.

```java
// Base — CRTP
public abstract class TestDataFactory<T extends TestDataFactory<T>> {
    @SuppressWarnings("unchecked")
    protected final T self() { return (T) this; }

    public T withNonExistentId() {
        this.id = 999_999_999L;
        return self();   // returns PetTestDataFactory, InsuranceTestDataFactory, etc.
    }
}

// Subclass — type-safe chain preserved
public final class PetTestDataFactory
        extends TestDataFactory<PetTestDataFactory> {

    public PetTestDataFactory withName(String name) {
        this.name = name;
        return this;
    }
}

// Usage — one import, full chain, compile-time safe
Map<String, Object> pet = PetTestDataFactory.create()
    .withNonExistentId()    // inherited from base ← returns PetTestDataFactory
    .withName("Buddy")      // PetStore native
    .withStatus("available")
    .build();
```

---

### ApiClientFactory — Static Factory Methods

One static method per target server, each returning an `ApiClient`
configured for that server's base URL. A test calls the method for the
server it talks to; `forUrl()` covers any other URL.

```java
// PetStore — primary API
ApiClient api = ApiClientFactory.forPrimaryApi();

// Insurance / Healthcare claims — the class's own WireMock server (free port)
WireMockHelper wireMock = WireMockHelper.startFor(getClass());
ApiClient api = ApiClientFactory.forWireMock(wireMock.port());

// Healthcare Patient / Encounter — real FHIR server
ApiClient api = ApiClientFactory.forFhirApi();

// Any custom URL (staging, etc.)
ApiClient api = ApiClientFactory.forUrl("https://staging.myapi.com/v1");

// Usage — identical regardless of server
Response r = api.get("/Patient/TEST-12345678");
Response r = api.post("/claims", claimPayload);
```

---

### AsyncApiClient — Async Polling Patterns

Models real-world async workflows in healthcare and insurance:

```java
// Poll until prior auth decision arrives
Response decision = AsyncApiClient.pollUntilTerminal(
    api,
    "/Claim/" + priorAuthId,
    "status",
    List.of("approved", "denied", "pended"),
    300,   // 5 minute timeout
    10     // poll every 10 seconds
);

// Exponential backoff for long-running underwriting
Response result = AsyncApiClient.pollWithBackoff(
    api, path, "status", "complete",
    300,  // max 5 minutes
    2,    // start at 2 seconds
    30    // cap at 30 seconds
);
// polls at: 2s → 4s → 8s → 16s → 30s → 30s...
```

---

## AI Test Generation

The `TestGenerator` class reads an OpenAPI spec and writes Java test classes automatically.

```bash
# Set your LLM API key
export LLM_API_KEY=your_key_here

# Run the generator against the PetStore spec
./mvnw compile exec:java \
  -pl shared \
  -Dexec.classpathScope=compile \
  -Dexec.mainClass="com.aitesting.shared.ai.TestGeneratorRunner" \
  -Dexec.args="https://petstore.swagger.io/v2/swagger.json petstore"
```

Generated files land in `api/src/test/java/com/aitesting/api/aigenerated/<project>/` (package `com.aitesting.api.aigenerated.<project>`).

Each run also writes `target/ai-generation/run-metrics.json`: one row per LLM call (OpenAPI tag, model, input and output tokens, latency, stop reason, accepted and rejected classes with the reason) and totals; cost is filled in only when `LLM_INPUT_PRICE_PER_MTOK` and `LLM_OUTPUT_PRICE_PER_MTOK` (USD per million tokens) are set, otherwise it is `null`.

To evaluate by execution, run only the generated package (`-Dtest` overrides the gate's `**/aigenerated/**` exclude; failures are recorded, not fatal): `./mvnw -pl api clean test -Dtest='com.aitesting.api.aigenerated.petstore.**' -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.test.failure.ignore=true`.

Then `./mvnw exec:java -pl shared -Dexec.mainClass="com.aitesting.shared.ai.GenerationEvaluationRunner" -Dexec.args="petstore"` adds an `evaluation` block to `run-metrics.json` (run, passed, failed, errors, skipped, `total_crash`, `total_status_mismatch`, `total_value_mismatch`, and each failure per class with its `failure_kind`, exception `type`, message (up to 5 lines) and `expected` / `actual` when the message has them, `pass_rate`, `evaluated_against` = `BASE_URL`); optional `EVAL_MIN_PASS_RATE` makes it exit 4 below that rate.

---

## CI/CD

Every push to `main` or `develop`:

1. Builds the `shared` library
2. Starts the official `swaggerapi/petstore` image (pinned by tag and digest) as a service container, waits up to 60s for it, and runs the 73-test gate (1 skipped by design) with `BASE_URL=http://localhost:8080/v2` (3 test classes at a time; each WireMock class has its own server on a free port); live FHIR and UI tests are excluded
3. Generates an Allure HTML report
4. Publishes the report to GitHub Pages
5. Uploads artifacts for 30 days
6. Runs the 15 live FHIR tests in a separate `live-fhir-tests` job with `continue-on-error: true`, so a slow public server never fails the build
7. Runs the 30 PetStore API tests (1 skipped by design) against the public `petstore.swagger.io` in the `Live PetStore (non-blocking)` job with `continue-on-error: true`, to catch drift between the public site and the Docker image
8. Runs the 28 UI E2E tests (group `ui-live`, headless: 12 SauceDemo + 16 PetStore Swagger UI) in the `UI E2E (non-blocking)` job with `continue-on-error: true`, and uploads failure screenshots

Allure report: `https://njmarshall.github.io/ai-test-automation/allure-report/`

---

## Wiki

Ten pages of architecture documentation:

| Page | Description |
|---|---|
| [Framework Architecture](../../wiki/Framework-Architecture) | Design patterns, CRTP mechanics, debug walkthrough |
| [ApiClientFactory](../../wiki/ApiClientFactory) | Static factory methods — one configured client per server, WireMock integration |
| [AsyncApiClient](../../wiki/AsyncApiClient) | Polling strategies, timeout guidance, industry use cases |
| [Alternative Design Patterns](../../wiki/Alternative-Design-Patterns) | CRTP vs Delegation — full comparison |
| [Healthcare Industry Guide](../../wiki/Healthcare-Industry) | FHIR R4, HIPAA, async prior auth, 30 tests |
| [Insurance Industry Guide](../../wiki/Insurance-Industry) | Quote, policy, claims, async adjudication, 28 tests |
| [How to Add a New Industry](../../wiki/How-To-Add-New-Industry) | Step-by-step playbook for any new capstone |
| [IntelliJ Setup](../../wiki/IntelliJ-Setup-and-Debugging) | Open project, run tests, debug walkthrough |
| [UI Test Architecture](../../wiki/UI-Test-Architecture) | Selenium + Playwright layout, per-thread factories, non-blocking UI job, ui-shared/ roadmap |

---

## Author

**NJ Marshall** — Senior Software Engineer in Test | AI-Powered Test Automation

15+ years: Microsoft · Salesforce · TripIt (Concur) · Dalet (Ooyala) · Indeed · Finix

AWS Professional Certified · Healthcare FHIR R4 · Insurance Lifecycle · Async API Patterns

[github.com/njmarshall](https://github.com/njmarshall)

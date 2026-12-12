# Tutorial 4: The 3-Layer Testing Pyramid

Ekam MVI 1.0 ships `:ekam-testing` designed around a fast, flake-free **70 / 20 / 10** testing strategy (documented in [ADR-011](../adr/ADR-011.md)):

| Layer | Share | Runs On | Tooling | Goal |
| :--- | :-: | :--- | :--- | :--- |
| **Layer 1: Store & Logic** | **70%** | Pure JVM (~5 ms) | `StoreTestHarness`, `TestClock`, `TestEkamDispatchers` | Reducers, `Latest`/`Drop`/`Sequential` races, `RetryPolicy`, `onError`, platform fakes |
| **Layer 2: BDD Compose UI** | **20%** | JVM Robolectric (~1–2 s) | `EkamComposeRobot` (`given` / `whenUser` / `thenVerify`) | Real Compose rendering, `testTag` semantics, navigation, A/B variants — **no emulator** |
| **Layer 3: E2E Journeys** | **10%** | Device / Emulator | Android Studio Journeys (`.journey.xml`) | Natural-language smoke tests for critical checkout/onboarding flows |

---

## Layer 1: Deterministic Virtual-Time Store Tests (`StoreTestHarness`)

Test concurrency policies, backoff retries, and one-shot effects in milliseconds with zero real delays:

```kotlin
@OptIn(ExperimentalCoroutinesApi::class)
class SearchStoreTest {

  @Test
  fun `ConcurrencyPolicy Latest cancels stale typing and emits only newest results`() {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) {
      val handler = object : EffectHandler<SearchContract.Command, SearchContract.Intent> {
        override suspend fun handle(
          command: SearchContract.Command,
          emit: suspend (SearchContract.Intent) -> Unit,
        ) {
          if (command is SearchContract.Command.Fetch) {
            delay(200)
            emit(SearchContract.Intent.Loaded(listOf("Result for ${command.query}")))
          }
        }
      }

      val store = EkamStore(
        name = "SearchTestStore",
        initialState = SearchContract.State(),
        reducer = SearchReducer(),
        effectHandler = handler,
        parentScope = this,
        dispatchers = TestEkamDispatchers(dispatcher),
        clock = TestClock(),
        enableInspector = false,
      )

      store.test(this) {
        send(SearchContract.Intent.QueryChanged("eth"))
        advanceTimeBy(50) // Still in flight!
        send(SearchContract.Intent.QueryChanged("ethiopia"))
        advanceUntilIdle()

        assertState("Only newest query should win") {
          it.results.dataOrNull() == listOf("Result for ethiopia")
        }
        assertNoEffects()
      }
    }
  }
}
```

### Testing Platform Ports with `TestClock` and `InMemoryKeyValueStore`

Because every platform port is a clean interface, testing cooldowns, A/B bucketing, or auth headers takes milliseconds:

```kotlin
@Test
fun `throttled reviewer enforces min actions and 7-day cooldown`() = runTest {
  val clock = TestClock(1_700_000_000_000L)
  val reviewer = DefaultThrottledAppReviewer(
    kvStore = InMemoryKeyValueStore(),
    clock = clock,
    minActionsRequired = 2,
  )

  // 1st action is throttled
  assertTrue(reviewer.recordQualifyingAction("order_1") is ReviewPromptResult.ThrottledMinActions)
  // 2nd action triggers
  assertTrue(reviewer.recordQualifyingAction("order_2") is ReviewPromptResult.Triggered)
  // 3rd action within 7 days is throttled by cooldown
  assertTrue(reviewer.recordQualifyingAction("order_3") is ReviewPromptResult.ThrottledCooldown)

  // Advance virtual clock by 8 days -> triggers again!
  clock.advanceBy(8L * 24L * 60L * 60L * 1000L)
  assertTrue(reviewer.recordQualifyingAction("order_4") is ReviewPromptResult.Triggered)
}
```

---

## Layer 2: BDD Compose UI Testing (`EkamComposeRobot` on Robolectric)

Separate **what the user does** (readable BDD steps) from **how Compose finds nodes** (`testTag` selectors inside a Robot class):

### Step 1: Create a Feature Robot

```kotlin
class TasksRobot(rule: ComposeTestRule) : EkamComposeRobot(rule) {
  fun searchFor(query: String) {
    typeIntoTag("tasks_search_input", query)
  }

  fun assertTaskVisible(title: String) {
    assertTextVisible(title)
  }
}
```

### Step 2: Write Living-Spec BDD Tests

```kotlin
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class TasksRobotTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `user searches tasks and sees matching item`() {
    composeRule.setContent { TasksScreen(store = testStore) }

    TasksRobot(composeRule)
      .given("Tasks screen is rendered") {
        assertTagVisible("tasks_search_input")
      }
      .whenUser("User types 'Espresso' into search") {
        searchFor("Espresso")
      }
      .thenVerify("Matching task appears in the list") {
        assertTaskVisible("Dial in Espresso")
      }
  }
}
```

Run both Layer 1 and Layer 2 together without booting an emulator:

```bash
./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest
```

---

## Layer 3: Android Studio Journeys (`.journey.xml`)

For release-gating end-to-end flows on real emulators or Firebase Test Lab, add concise natural-language journeys under `app/src/journeysTest/`:

```xml
<journey name="RoastOps Checkout Journey">
  <description>Verifies browsing specialty beans, adding to cart, and completing checkout.</description>
  <actions>
    <action>Wait for the RoastOps coffee catalog to finish loading.</action>
    <action>Tap on the Yirgacheffe Kochere coffee card to open its detail screen.</action>
    <action>Tap Add to Cart, open the Cart, and tap the Checkout button.</action>
    <action>Verify that the Order Receipt screen appears with a generated Order ID.</action>
  </actions>
</journey>
```

Next up: **[Tutorial 5: Customizing All 15 Platform Ports](tutorials/05-customizing-platform-ports.md)** — learn how to plug in Firebase, LaunchDarkly, Statsig, Sentry, Retrofit/Ktor, Play Core, and custom AI!

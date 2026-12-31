# Repository Guidelines

## Project Overview

LiquidBounce is a GPL-3.0 Fabric client mod for Minecraft 26.4.1. The client is Kotlin, Java is used for mixins, and the UI is
a Svelte theme (`src-theme`) shown in an embedded browser. Add-ons compile against everything marked `@AddonApi`. The
default branch is `main`; the edition is still named `nextgen` in `gradle.properties`.

## Architecture & Data Flow

```mermaid
flowchart LR
    MC["Minecraft client"] -->|"injection/mixins"| EM["EventManager.callEvent"]
    EM --> EL["EventListener hooks: modules, modes, managers"]
    EL -->|"game calls, packets, RotationManager"| MC
    EL <-->|"Value / ValueGroup"| CS[("ConfigSystem JSON")]
    EM -->|"WebSocketEvent"| IS["ClientInteropServer (Ktor, 127.0.0.1)"]
    IS -->|"WebSocket /"| UI["src-theme (Svelte)"]
    UI -->|"REST /api/v1/client"| IS
    IS --> EL
```

- No `ModInitializer`: `fabric.mod.json` lists no entrypoints. `MixinMinecraft` fires `ClientStartEvent`; `LiquidBounce.kt`
  then starts the managers, registers commands and modules, starts the interop server and theme, and loads the configs.
- Everything reacts to events. A hook only runs while its `EventListener.running` is true: a module when in game and
  enabled, a `Mode` when selected and its parent is running. A throwing hook is logged and the other hooks still run.
- Settings are one tree: `Value` in `ValueGroup` in `ClientModule`. `ConfigSystem` stores it as JSON in
  `<game dir>/LiquidBounce`, and the theme reads and writes the same tree over REST.
- The theme only renders. Events reach it when they implement `WebSocketEvent`, under their `@Tag` name.
- Player simulation, pathfinding and navigation are not in this repository. They come from the Minecraft Agent library
  (`net.ccbluex.agent`, `libs.bundles.minecraft.agent`); `toAgent()` and `toMinecraft()` convert between its types and
  the game's. The client's side is `utils/entity/PlayerSimulationCache` and `utils/navigation/Navigator`.

## Key Directories

Kotlin paths are relative to `src/main/kotlin/net/ccbluex/liquidbounce/`.

- `features/module/modules/<category>/`: modules. A larger one gets a folder with `modes/` or `features/`.
- `features/command/commands/<area>/`, `features/command/brigadier/` (command DSL).
- `features/addon/`, `features/marketplace/`: add-on API and marketplace items.
- `event/`, `event/events/<Area>Events.kt`: the bus and every event class.
- `config/types/`: values and groups. `utils/<topic>/`: shared helpers by what they work on (`aiming`, `block`,
  `combat`, `entity`, `inventory`, `math`, `render`, ...). Generic helpers go here, not into the module that needed
  them first.
- `render/`: pipelines, shaders, fonts, `RenderShortcuts.kt`.
- `integration/interop/protocol/rest/v1/{client,game,features}/`: REST routes. `integration/theme/`,
  `integration/backend/` (browser).
- `src/main/java/net/ccbluex/liquidbounce/injection/mixins/<target package>/`: mixins.
- `src/main/resources/resources/liquidbounce/`: `lang/`, shaders, fonts, sounds.
- `src-theme/src/`: `routes/` (one folder per screen), `integration/` (typed REST and WebSocket client).
- `src/test/`, `src/gametest/`, `src/gametestHarness/` (published for add-on tests), `buildSrc/` (Gradle helpers).

## Development Commands

```bash
./gradlew runClient          # dev client; builds the theme first
./gradlew build              # the pull request check: compile, theme, unit tests, detekt
./gradlew test --tests 'net.ccbluex.liquidbounce.utils.aiming.data.RotationTest'
./gradlew detekt             # config/detekt/detekt.yml
./gradlew check              # tests plus detektMain detektTest detektGametest detektGametestHarness
./gradlew updateKotlinAbi    # after a deliberate @AddonApi change; commit api/LiquidBounce.api
./gradlew genSources         # decompiled Minecraft sources to read

# client game tests, headless
SDL_VIDEO_FORCE_EGL=1 xvfb-run -a -s "-screen 0 1280x720x24" ./gradlew runClientGameTest -PgameTestNavigation=false

cd src-theme && npm ci && npm run check   # svelte-check; `npm run dev` serves the theme live
```

Live theme: start the client, `npm run dev`, then `.client theme set <dev url>` in game.

## Code Conventions & Common Patterns

Every rule below holds for every contributor and overrides a tool's own defaults.

### Scope

- Stay inside the ask: no extra features, options, files or "while I was here" fixes. One pull request, one concern.
- Write the least code that fully solves it. Search first and extend what the client has (a parameter, an overload, an
  extension in the file that owns the type). Delete what the change makes obsolete, debug helpers and empty branches
  included. No abstraction, option or helper "for later".
- A function lives on the type it works on, not in the module that needed it first. One that builds or converts a
  `Color4b` is a companion function next to `Color4b.ofHSB`; one on an `AABB`, `Vec3` or `Std140Builder` is an
  extension in the file that holds that type's others (`AABB.firstHit` in `utils/math/BoxExtensions.kt`,
  `putVec4(Color4b)` in `utils/render/RenderExtensions.kt`); plain math goes to `utils/math/`. A `private fun` in a
  module that only builds, converts or measures such a type (a color from a temperature, a hit point on a box) is in
  the wrong place. A block written a second time becomes a function on the type it builds, and a near miss of an
  existing function becomes a parameter of it, not a workaround next to it.
- Before calling a change done, read its diff for every new function and copied block, and search for each by name
  and by formula: `Mth`, `ARGB`, `Easing`, `CachedUniform`, `LazyRenderTargetHolder` and the extension files above
  already hold most of what new code writes again.
- Use the client's own parts instead of rebuilding them: a HUD element is a theme component fed by an event, not a
  native draw; a group with its own switch is a `ToggleableValueGroup`, not a `ValueGroup` with an `Enabled` boolean;
  swing, click and target settings come from `SwingMode`, `Clicker` and `TargetSelector`; which entities a module
  attacks or shows comes from its own `CustomTargets`, not from `shouldBeAttacked()` or `shouldBeShown()`; inventory
  work is an `inventoryPlan`; player simulation and pathfinding come from Minecraft Agent, never from a second copy
  here.
- A feature spreads over the packages its parts belong to (settings, rendering, physics, events). One file or package
  holding everything a feature touched is a dump: split it.
- Nothing personal or environment-specific hardcoded (paths, hosts, account names).

### Names

- Mojang official mappings (`ClientLevel`, `LocalPlayer`, `Identifier`). New names use the game's words (`level`, `pos`,
  `xRot`/`yRot`, `deltaMovement`, `onGround`, `tickCount`) and its grammar: a class is the thing (`MoveControl`, the
  qualifier first: `FlyingMoveControl`), a method is a plain verb or state question (`tick()`, `stop()`, `isDone()`,
  `canUse()`), a boolean starts with `is`, `has`, `can` or `should`, a field is a short noun (`speedModifier`). Never
  reuse the name of a Minecraft class for something else. Where the client already has a name (`world`,
  `Rotation.yaw`), new code keeps using it. A setting's property is named after its setting (`autoMace`).
- `ModuleX`, `CommandX`, `MixinX` (X is the target class), events `XEvent`.
- Every file and top-level class in a module's folder, subfolders included, starts with the module's name without
  `Module`, the way modes do: `FlyVanilla`, `KillAuraFightBot`, `ScaffoldMovementPlanner`. Never a bare
  `Prediction.kt` or `Routing.kt` there: such names fill the IDE's class lookup and nobody can tell them apart.
- Shared code outside a module's folder (`utils/`, `render/`, `integration/`) is named after the concept it is, not
  a feature glued onto a role word (`<Feature>Client`, `<Feature>Settings`, `<Feature>Dispatcher`): the package
  already names the feature. The client's own kinds keep their suffix (`RotationsValueGroup`, `XEvent`,
  `XFunctions.kt`). No near-synonyms around one concept (`TeleportRoute`, `TeleportPlan`, `TeleportTrip`); when
  variants share a shape, write it once.
- No `resolve` in new names or KDoc: name a lookup after what it returns (`subscribedItem(input)`).
- `mc`, `player`, `world`, `network`, `interaction` come from `MinecraftShortcuts`; all but `mc` throw outside a game.
- Module, mode and value names are PascalCase literals (`"AutoRod"`, `"BypassVanillaCheck"`), short nouns and not
  sentences, and are the config keys. Renaming one drops users' saved settings unless the old name is passed as
  `aliases = listOf("Old")`. Removing one drops them: the pull request says so, and its keys leave every locale.

### Adding things

Module:

1. `object ModuleX : ClientModule("X", ModuleCategories.MOVEMENT)` in `features/module/modules/<category>/`.
2. Import it and add it to the `builtin` array in `ModuleManager.registerInbuilt()`, under its category comment.
3. Add `liquidbounce.module.x.description` to `lang/en_us.json` (lowerCamelCase name; startup warns when missing). Chat
   texts are `liquidbounce.module.x.messages.<key>`, read with `message("key")`. Setting names are not translated.
   Only `en_us.json` needs a key: the other locales fall back to it.

Command:

1. `object CommandX : CommandRegistrar` with `dispatcher.register("x") { literal("sub") { exec { ... } } }`; `execSuspend`
   for suspending work, `throw CommandException(t("key"))` for user errors.
2. Add `register(CommandX)` to `CommandManager.registerInbuilt()`.
3. Add its `liquidbounce.command.x.*` keys to `en_us.json`. `TranslationKeysTest` fails on a literal
   `translation("liquidbounce...")` key that is missing there.

Event:

1. Declare it in `event/events/<Area>Events.kt` with a unique `@Tag("name")`.
2. Add it to `ALL_EVENT_CLASSES` in `EventManager.kt` (`EventClassRegistryTest` checks tags).
3. For the theme: implement `WebSocketEvent` and add it to `src-theme/src/integration/events.ts`.

Mixin:

1. `injection/mixins/<target package>/MixinX.java`. Fire an event or call a Kotlin object
   (`EventManager.INSTANCE.callEvent(...)`); the logic stays in Kotlin.
2. Add it to the `client` array of `liquidbounce.mixins.json`. `defaultRequire` is 1: an injector without a target
   stops the game at startup.
3. Private or final members go into `liquidbounce.accesswidener` (official names), not reflection.

REST route: `fun Route.xRoutes()` in an `XFunctions.kt`, called from `InteropFunctionRegistry.kt`, plus the typed call
in `src-theme/src/integration/rest.ts` and its types in `types.ts`.

HUD element: `src-theme/src/routes/hud/elements/X.svelte`, its settings in `src-theme/public/components/x.json`, its
name in `components` of `src-theme/public/metadata.json`, a branch in `routes/hud/Hud.svelte`, and one `WebSocketEvent`
from the client that feeds it.

### Settings

```kotlin
object ModuleX : ClientModule("X", ModuleCategories.COMBAT) {
    private val range by float("Range", 4.2f, 1f..8f)
    private val delay by intRange("Delay", 2..4, 0..20, "ticks")
    internal val modes = choices("Mode", XLegit, arrayOf(XLegit, XPacket)).apply { tagBy(this) }

    init { tree(Visuals) }

    @Suppress("unused")
    private val repeatable = tickHandler {
        waitTicks(delay.random())
    }
}

internal object XLegit : Mode("Legit") {
    override val parent: ModeValueGroup<*>
        get() = ModuleX.modes
}
```

- Delegates live on `ValueGroup`: `boolean`, `int`, `float`, `intRange`, `floatRange`, `text`, `enumChoice` (enum
  implementing `Tagged`), `multiEnumChoice`, `color`, `bind`, `block`, `item`, `curve`.
- Groups: `object Visuals : ValueGroup("Visuals")`, or `ToggleableValueGroup(parent, "Name", enabled)` for a group with
  its own switch and hooks. Attach with `tree(...)`.
- `Value.onChange { }` may replace the incoming value, `onChanged { }` runs after it is set.

### Events and async

- Hooks are stored in properties named `...Handler` (`repeatable` for a `tickHandler`) with `@Suppress("unused")`:
  `private val packetHandler = handler<PacketEvent> { event -> }`.
  Order with the constants in `EventPriorityConvention`.
- `tickHandler { }` is a coroutine per game tick that skips ticks while it is suspended (`waitTicks`, `tickUntil`,
  `waitMatches`). Use `handler<GameTickEvent>` when nothing suspends. `sequenceHandler<T>` starts one coroutine per
  event; once it suspends, the event has already been delivered and changing it does nothing.
- A delay, cooldown or timeout is a wait in a `tickHandler`: `waitTicks(n)`, `tickUntil { }` or
  `tickConditional(n) { }`, not a field counted up every tick.
- `requires { condition }` in a suspending handler (`event/Guards.kt`) ends the run quietly once the condition fails;
  it is read again on every waited tick. `val slot by requires { ... }` gives the value read last. Use it instead of
  checking again after every wait.
- Inventory work is `inventoryPlan(constraints) { perform(action) }` (`utils/inventory/InventoryPlan.kt`). A run that
  something else changes the inventory under ends, and the next tick plans again.
- Network and disk work runs on `ioScope` / `withScope { }` (`api/core/HttpClient.kt`). `Dispatchers.Main` is the game
  thread; game state is only touched there.
- Rotations go through `rotateTo(...)` of the `RotationsValueGroup`. Its trailing lambda is asked every tick until it
  returns `true`, with the rotation of this tick's movement packet, which the server does not have yet. A block or
  entity click goes from there through `PostRotationExecutor.addTask`, an item use through
  `PostRotationExecutor.useItem`. What needs the server to have the rotation checks `isMetByServer` of the
  `RotationTarget` it returns; a sequence waits with `tickUntil { rotations.rotateTo(...).isMetByServer }`. Block
  lookups over loaded chunks subscribe to `ChunkScanner`.
- Output: `logger` or `clientLogger("Name")` for logs, `chat(...)` and `notification(...)` for the player.
  `print`/`println` are forbidden by detekt. `ErrorHandler.fatal` is for errors the client cannot continue from.

### Style

- 4 spaces, LF, 120 columns, no star imports, braces on every multi-line `if`.
- detekt findings fail the build: a call with more than 4 arguments that names none, over 7 parameters, cognitive
  complexity over 16, more than 4 returns outside guard clauses, functions over 60 lines. Fix the code: split the
  function or file. `@Suppress("detekt:...")` only where splitting makes it worse (one command tree), never to keep a
  large file or class, and nothing new goes into `config/detekt/baseline.xml`.
- Also forbidden: `LinkedList`, `Stack`, `Vector`, `Hashtable`, `measureTimeMillis`, `GL11.glBindTexture`.
- Import classes instead of writing qualified names; alias on a clash.
- Every `.kt` and `.java` file starts with the GPL header (copy it from a neighbour, current year).
- No comments in new code: no `//`, no block comment and no KDoc, in Kotlin, Java, tests, the theme and workflows
  alike. Where something seems to need one, leave it out and say so in a review comment on that line of the pull
  request; a maintainer decides. A comment the change only moves or edits stays, and a directive
  (`<!-- svelte-ignore ... -->`) is not a comment.
- The exception is KDoc on a bypass: `@anticheat`, `@anticheatVersion`, `@testedOn`, `@note`. `@author` sparingly, no
  other tags.
- A value Minecraft defines comes from Minecraft, never from a literal or a constant of our own:
  `LivingEntity.BASE_JUMP_POWER` and not `0.42`, `LivingEntity.DEFAULT_BASE_GRAVITY`, `Inventory.SELECTION_SIZE`,
  `EntityEvent.DEATH`, `Mth.DEG_TO_RAD`. What depends on the player is read from the player (`player.jumpPower`,
  `player.getAttributeValue(Attributes.ATTACK_DAMAGE)`). Search the decompiled sources (`./gradlew genSources`)
  before writing a number that describes the game.
- No named constant for a value of our own that nobody tunes: used once, it is written as a literal where it is
  used. A constant is for a value more than one place must agree on, or a real tuning point (a timeout, a limit, a
  protocol value).
- New Java needs a reason (mixins) and JSpecify nullability annotations.
- `-Xcollection-literals` and `-Xcompanion-blocks-and-extensions` are enabled, so that syntax in the sources is valid.
- `@AddonApi` members look unused here and are public API. `checkKotlinAbi` compares them with `api/LiquidBounce.api`.
- Theme: Svelte 5, TypeScript, SCSS. State in `writable` stores, colors from the CSS variables in `src/colors.scss`,
  client access only through `src/integration/`. No i18n layer and no linter. `src-theme` is also published on its own,
  so it must build standalone. The client computes and the theme shows: a number on screen arrives by event or REST.
  Reuse the existing components, styles and the icons in `src-theme/public/img/`; no new button styles or color tokens,
  and never a hand-drawn SVG icon or logo. Ask when nothing fits; an icon taken from elsewhere needs a maintainer's
  yes and its source and licence in the pull request. The rules on scope, names and comments hold in the theme too;
  the column and detekt limits are Kotlin's.

### Commits, pull requests and issues

- `type(Scope): subject`, subject in lowercase (names keep their capitals) without a period. Scope is the module the
  change is for, without `Module` (`fix(Sprint)`, `feat(AntiBot)`), a part of it (`feat(Render/2D)`), or a lowercase
  area such as `interop`, `render`, `theme`, `command` or `ci`; none only when no single one fits. The subject says
  what changed in 2 to 6 words and under 50 characters, as a noun phrase (`feat(AntiBot): tab list grace period`) or
  a short verb phrase (`fix(ResourceSpoofer): respond during configuration phase`): no "with ..." clause, no
  "and ..." list, no filler adjectives (`improved`, `new`, `better`). A subject that needs a list is two pull
  requests. No body unless the subject leaves the reader guessing.
- AI use is named in one place only: the `Agent:` line that ends a pull request or an issue. No `Co-Authored-By:`
  trailer for an AI tool, no session trailer and no "Generated with ..." line, in commits and in pull requests. Code
  and docs never mention AI.
- Branches: `feat/...`, `fix/...`, `refactor/...`, `chore/...`, one concern each. Never force-push a branch with an
  open pull request: push a new commit, it is squash-merged anyway. Commit and push only when asked.
- Never commit `.env`, credentials, tokens, local run scripts, planning notes or scratch files, and never add a file to
  `.gitignore` to keep it out of a commit.
- Pull request title: the squash subject. Body: one or two sentences on what changed for the user and why, then at
  most five numbered points a reader would otherwise miss (a renamed or removed setting, a config or protocol
  change), then a screenshot of every visible change and a clip when something moves (a GIF or an uploaded video,
  not a bare link). A new or changed `@AddonApi` is shown as one code block of the calls. A fixed issue gets
  `Closes #123` on a line of its own.
- Not in the body: feature essays, how it works inside, how it was tested, "try it" steps, file or setting
  inventories, notes on which pull request it builds on. A table only for what a reader compares side by side
  (modes and what each does, benchmark results, light and dark screenshots), never for what changed. Bold only for
  a warning. No em dashes, no marketing words.
- A pull request in which an agent wrote code ends with one line naming every tool and model that did, several
  separated by commas: `Agent: Claude Code (claude-opus-5-5)`. No line means no agent wrote code. An agent that
  changes code in someone else's pull request adds its own tool and model to the line and never guesses what the
  author used.
- Unfinished work is a draft with `> [!WARNING]` and what is missing on top, plus a `### TODO` checklist.
- An issue is one problem: one bug that was reproduced in the running game on the latest build, or one feature
  request. No audits, no lists of findings, no possible bugs from reading code that nobody ran. An agent that found a
  bug and can fix it opens a pull request with the fix instead.
- Issue title: the problem as a user meets it, in one line, without tags, counts or commit hashes. Body: what
  happens, what was expected, the steps, version and log, as the issue form asks. Without the log it stays under 20
  lines; long output goes into `<details>`.
- An issue an agent wrote ends with one line naming the tool and model: `Agent: Claude Code (claude-opus-5-5)`.
  Nothing else about the agent goes into the issue.
- Not in an issue, a comment or a review: how it was found, statistics, severity essays, disclaimers, checklists for
  maintainers to tick, offers of more material. Say the one thing, with file and line where it helps. The wording
  rules for pull request bodies hold here too.
- `README.md` never takes a change note. This file takes only what the next agent would get wrong, and a change that
  makes a sentence here wrong corrects it in the same pull request. `CLAUDE.md` only imports it.

## Important Files

- `src/main/kotlin/net/ccbluex/liquidbounce/LiquidBounce.kt`: startup order.
- `event/EventManager.kt`, `event/SuspendHandlers.kt`, `event/CoroutineTicker.kt`.
- `features/module/ClientModule.kt`, `features/module/ModuleManager.kt`, `features/command/CommandManager.kt`.
- `config/types/group/ValueGroup.kt` (all setting delegates), `config/ConfigSystem.kt`.
- `integration/interop/ClientInteropServer.kt`, `integration/interop/protocol/rest/v1/InteropFunctionRegistry.kt`.
- `src/main/resources/`: `fabric.mod.json` (templated by `processResources`), `liquidbounce.mixins.json`,
  `liquidbounce.accesswidener`, `resources/liquidbounce/lang/en_us.json` (source and fallback for all locales).
- `gradle/libs.versions.toml` (all versions), `gradle.properties` (`mod_version`), `build.gradle.kts`.
- `config/detekt/detekt.yml`, `.github/CODING_STANDARDS.md`, `.github/workflows/build.yml`.
- `src-theme/src/integration/{rest,ws,events,types}.ts`.

## Runtime/Tooling Preferences

- JDK 25, Kotlin 2.5.0, Gradle through `./gradlew` only (9.9.4), Fabric Loom.
- Node.js (CI uses 24) with npm and `src-theme/package-lock.json`. `processResources` depends on `npmInstallTheme`
  (`npm ci`) and `buildTheme`, so every Gradle build needs `node` and `npm` on the PATH. No other package manager.
- The Gradle daemon takes a 4 GB heap (`gradle.properties`). On a small machine: `./gradlew -Dorg.gradle.jvmargs=-Xmx2g ...`.
- A library that ships inside the jar is declared `jij(libs.x)` in `build.gradle.kts`. Mods only needed while developing
  are `compileOnly` plus `localRuntime`.
- A new dependency needs a reason; never add one for a few lines of code. Remove unused ones.

## Testing & QA

- Unit tests: `src/test/kotlin`, same packages as the code, `kotlin.test` on JUnit 5, backticked sentence names, no
  mocking library. Tests that need registries call `MinecraftBootstrap.ensureInitialized()`; helpers are in
  `src/test/kotlin/net/ccbluex/liquidbounce/test/`.
- Client game tests: `src/gametest/kotlin/net/ccbluex/liquidbounce/gametest/XGameTest.kt`. The base class says where
  it plays: `ClientGameTest` (no world), `SingleplayerGameTest` (integrated server), `ServerGameTest` (game test
  server; needs `GAMETEST_API_TOKEN` or `GAMETEST_SERVER_ADDRESS`, anticheat from `GAMETEST_SERVER_ANTICHEAT`).
- Register a game test class under `fabric-client-gametest` in `src/gametest/resources/fabric.mod.json`. Navigation
  tests are listed in `navigation/NavigationGameTests.kt` instead.
- Game test helpers: `GameTestSupport.kt` (`command`, `suggest`, `restoring`, `onClient`) and `src/gametestHarness`
  (`enable`, `disable`, `configure`). Game tests see `internal` declarations of the client.
- The game test client starts without browser, theme, deep learning, chat, API requests and Discord; `-PgameTestFull`
  starts them. `-PgameTestServerOnly=Harness,Sprint` limits the run to those tests. The task stops after 30 minutes;
  logs and screenshots land in `build/run/clientGameTest/`.
- CI on a pull request: `verify-pr` (`./gradlew build`) and `gametest` for `local`, `vanilla` and `grim`. Intave and MX
  are only for tests aimed at them, never for a test Grim already runs: such a test adds a `gametest` entry of its own
  that runs it alone (`-PgameTestServerOnly`). Navigation game tests only run when the pull request touches navigation
  code. Pushes to `main` build without tests and detekt.
- No coverage tooling and no coverage threshold.
- Verify with the real thing before calling a change done: `./gradlew build`, its test, the game. Say what was not run.
- A new CI job gets `timeout-minutes`, a task that starts the game a Gradle `timeout`.

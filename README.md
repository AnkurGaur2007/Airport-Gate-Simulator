# Gate Expectations

An airport-day simulator that asks one question: when planes run late, which way of choosing gates copes best? It runs the same day three times - once with a plan made in the morning, once with a rule that grabs the closest free gate, and once with a method that looks a few flights ahead - then shows the day as an interactive story.

## Pitch

Gate Expectations is an educational, self-contained project. A fictional airport has 18 gates, three buildings and five made-up days, including a stormy Thursday. The same flights, delays, gate closures, aircraft swaps and cancellations are played through three strategies. The backend scores hassle in passenger-minutes; the front end shows the person-day total as "hassle points". The front end is a hand-written, retro "airport sticker book" with a day player, live counters, a scoreboard and notes about what is made up. No real flight data is used.

## How to use the app

Need the server running on your machine, then open the local address in a browser.

1. Start the server (see Build and run below) and open `http://127.0.0.1:8098/`.
2. Scroll through the story scenes, or use the skip link "Skip to the day".
3. In "Watch the day", pick one of the five days, set a day number or press "Roll a new day number". The minus and plus buttons step the day number by one. Choose helpers with the luggage-tag buttons, or press "All three". On desktop, "Side by side" shows two helpers on one clock. "Reset to Thunderstorm Thursday, day 202" goes back to the default day.
4. Press Play, change the speed, drag the time bar, or click a pin to jump to a key moment. Click the player first, then use Space (play/pause), Left/Right (10 minutes), Home/End. Click a story line in "What happened" to jump to that moment.
5. In "Who coped best?", read the scoreboard for the current day. "Try a new day number" rolls a new day number and returns to the day player.
6. The address keeps the current preset, day number and helpers (for example `?preset=thunderstorm-thursday&seed=202&helpers=plan,grab,lookahead`). Use "Copy link to this day" to share it. The last day you picked is saved in the browser. URL values win over the saved choice.
7. "Calm mode" (button at the lower right) turns off motion, smooth scrolling, grain, cursor follower and flip rotation; cards crossfade instead. It is saved in the browser and reloads the page. Adding `?calm=1` to the address also starts in calm mode. The operating system's reduce-motion setting has the same effect.

## How the simulation works

- **Airport layout.** 18 gates across three buildings: domestic terminal (HALL_A, gates A1-A8), international terminal (HALL_B, gates B1-B6) and a satellite reached by a short train (HALL_C, gates C1-C4). Four walkways connect buildings to gate rows; `pierLinkM = 120` metres for the single standard walkway link. Gate-to-gate walking metres come from a full 18x18 matrix. Walking speed is 75 m per minute. Remote parking adds 150 m of walking and a 12-minute bus ride. Gate sizes: REGIONAL accepts small aircraft, NARROW accepts REGIONAL and NARROW, WIDE accepts all three. An international flag says which gates can take flights to other countries.
- **Aircraft.** Seven aircraft types, each with a seat count, minimum gate size, minimum ground time and whether it is wide-body. Four airlines with fleets. Passenger counts are whole numbers. A swap picks any aircraft type in the new size class and rescales passenger counts.
- **Schedule and disruption model.** Each preset generates a full day (05:00 start, minute 0): scheduled arrivals and departures, hidden lateness and overrun, weather windows (STORM or FOG), gate outages, aircraft swaps and cancellations. Weather adds ground holds to pushback; outages close gates after they are announced; swaps and cancellations are announced before scheduled arrival. Five presets: calm-tuesday (default seed 101), thunderstorm-thursday (202), holiday-friday (303), foggy-morning (404), gate-outage-chaos (505). Seeds are 0..999999.
- **What the strategies can and cannot see.** Strategies see only public information: the schedule, announced swaps and cancellations, announced closures, revised expected arrival times and the public history of docked and completed flights. They never see hidden truth. Expected arrival revisions arrive during the day; a planned ready time is the latest revealed expected arrival, otherwise the scheduled arrival.
- **Docking rules.** A plane needs a compatible free gate when it is ready. If no compatible gate is free, it waits. After waiting 25 minutes (`maxHoldMinutes`) a forced remote assignment parks it out on the airfield with a bus ride (12 minutes). A gate change announced inside 45 minutes of scheduled departure becomes a change passengers are told about (`gateChangeAnnouncedMinutes`). Turn time at the gate is the aircraft's true turn time; pushback is delayed by weather holds when it falls inside a weather window.
- **Scoring weights (v1, from `/api/meta`).** `walkWeight = 1`, `delayWeight = 2`, `missedConnectionPenalty = 240` passenger-minutes, `busPenalty = 12` per passenger, `gateChangePenalty = 10` per affected passenger, `maxHoldMinutes = 25`, `replanHorizonMinutes = 180`, `greedyRemoteThresholdMinutes = 20`, `gateChangeAnnouncedMinutes = 45`, `deplaneMinutes = 10`, `minConnectionBufferMinutes = 15`, `borderHallMeters = 300`.
- **Hassle and person-days.** Hassle is a total in passenger-minutes: walking minutes x1, waiting minutes x2, missed next-flight penalty, bus rides, and gate-change penalty. `person-days = hassle.personDays = hassle.total / 1440`. The front end labels this number "hassle points". Several metrics (walking km, missed passengers, bussed passengers, gate changes) come from the same run and are exposed in run metrics and compare summaries.

## The three strategies

- **Static (Plan-A Pam)** plans every flight at minute 0 from scheduled times and keeps the plan. It only repairs an assignment when a rule forces it (closed gate, incompatible size, cancelled flight). It is the value-of-replanning baseline.
- **Greedy (Quick Quentin)** decides again at each replanning point. It picks the closest free compatible gate right now, with a simple cost rule, and chooses remote parking only when no compatible gate is predicted within 20 minutes (`greedyRemoteThresholdMinutes`).
- **DP (Prof. Lookahead)** decides again at each replanning point. At each point it solves a window of the next `W = 6` turns with up to `K = 5` candidate gates plus remote, under a budget of 400,000 states, and keeps the new plan only if the window cost improves. It is exact **inside the window** under the cost model and candidate set: every option in that window is searched by dynamic programming over (turn index, gate availability mask). The whole-day problem is NP-hard (it contains multi-machine interval scheduling with compatibility and walking costs), so the method limits itself to a small rolling window and a pruned candidate set; it is not a whole-day optimum. No scenario parameters or weights were tuned.

## Correctness evidence

The project has **no unit-test framework by design**. Correctness is checked by built-in selfchecks (`selfcheck`, `selfcheck --quick`, `selfcheck --http`).

- **Hand cases H1-H3b** pass in selfcheck (Greedy vs DP, Static vs Greedy/DP, equal-cost case, and the H3b remote/bus/missed comparison; the H3b erratum is recorded in `docs/hand-cases.md`).
- **Audit and validator:** all 150 runs (5 presets x seeds 0..9 x 3 strategies) passed `ScoreAuditor` (reported metrics match independent recomputation) and `RunValidator`.
- **Determinism:** 15 preset/strategy pairs produced identical run digests (timings excluded).
- **No-peeking:** 6 comparisons (3 strategies x hidden +20 delay / +20 overrun) had identical replan logs before the cutoff.
- **DP vs brute force:** 200 random windows (up to 5 turns, up to 6 gates, all gates as candidates) had equal optimal cost; DP was never worse than Greedy on the same window.
- **HTTP assertions:** `selfcheck --http` reports `40 passed, 0 failed` (route sync, contract sync, error codes, headers, caching, concurrency, static assets).
- **Full selfcheck:** `15 passed, 0 failed` (recorded in `docs/PROGRESS.md`); `--quick` reports `15 passed, 0 failed` on the current build.
- **Default-seed DP bookkeeping:** no window was shrunk (exact windows 120-170 of 150-200 across presets); DP run time stayed under the 8000 ms gate.

## Results

Default-seed CLI comparison (`compare --preset P`), person-days of hassle (lower is better); the last two columns are `dp - greedy` and `greedy - static` in the same order as the CLI table:

| Preset | Seed | Static | Greedy | DP | dp - greedy | greedy - static |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| calm-tuesday | 101 | 139.5908 | 132.8130 | 133.8836 | 1.0706 | -6.7778 |
| thunderstorm-thursday | 202 | 179.1821 | 151.9803 | 155.2079 | 3.2276 | -27.2018 |
| holiday-friday | 303 | 272.8040 | 230.4494 | 220.9952 | -9.4542 | -42.3546 |
| foggy-morning | 404 | 170.8436 | 181.1290 | 171.4098 | -9.7193 | 10.2855 |
| gate-outage-chaos | 505 | 151.2183 | 126.1955 | 127.9729 | 1.7774 | -25.0228 |

What the numbers show: on these default seeds DP beats Greedy on holiday-friday (-9.4542) and foggy-morning (-9.7193), and loses to Greedy on calm-tuesday, thunderstorm-thursday and gate-outage-chaos (worst +3.2276). Greedy beats Static on four of the five default seeds; on foggy-morning Greedy loses to Static by 10.2855. So there is no fixed winner on single days.

15-seed informational comparison report (recorded in `docs/PROGRESS.md`, 15 seeds per preset):

| Preset | Mean hassle Static / Greedy / DP | DP vs Greedy W/T/L | Greedy vs Static W/T/L |
| --- | --- | --- | --- |
| calm-tuesday | 174548.56 / 181502.90 / 171905.69 | 11 / 0 / 4 | 4 / 0 / 11 |
| thunderstorm-thursday | 258891.92 / 256710.33 / 244881.92 | 12 / 0 / 3 | 7 / 0 / 8 |
| holiday-friday | 345233.78 / 343832.78 / 320291.98 | 15 / 0 / 0 | 7 / 0 / 8 |
| foggy-morning | 203153.04 / 202457.76 / 185871.58 | 14 / 0 / 1 | 7 / 0 / 8 |
| gate-outage-chaos | 229916.94 / 221872.41 / 208704.00 | 12 / 0 / 3 | 9 / 0 / 6 |

On the 15-seed averages DP has the lowest mean hassle on all five presets. Greedy vs Static is split (Greedy wins 34 of 75 runs). No parameters or weights were tuned.

## Architecture

```mermaid
flowchart LR
  GEN[Scenario generator] --> SIM[Simulator]
  STR["Strategies: Static / Greedy / DP"] --> SIM
  SIM --> SCORE["Scoring, audit, validator, metrics"]
  SCORE --> API["Javalin HTTP API + CLI"]
  API --> UI["Static front end: HTML, CSS, ES modules, GSAP, ScrollTrigger, Lenis"]
```

- Java 21 bytecode (built with `--release 21`), Javalin 7.3.0, Jackson 2.23.1, slf4j-simple 2.0.20, Maven Shade plugin 3.6.2; one runnable jar.
- The server serves the API and the static front end from `src/main/resources/public` with a strict Content-Security-Policy (no inline styles or scripts, self-hosted assets only).
- The front end needs no build step and uses no framework. It is one stylesheet (`public/css/app.css`) and six flat ES modules under `public/js/`: `main.js` starts the app, `copy.js` holds every user-facing string, `core.js` holds config, the API client, helpers and the motion engine, `ui.js` holds the HUD, split-flap board, cursor follower and helper characters, `scenes.js` holds the story scenes and interactive airport map, and `day.js` holds the day player and gate board. The JavaScript modules are bundled and minified with esbuild (variable names shortened); the stylesheet keeps its numbered sections and readable formatting. Every number comes from the server API. GSAP, ScrollTrigger, Lenis, Bowlby One and DM Mono are vendored locally with license notes.

## Project structure

```
gate-expectations/
  pom.xml, mvnw, mvnw.cmd
  start.bat                              Windows double-click starter (builds if needed, serves on port 8098, opens the browser)
  scripts/run.sh, scripts/run.ps1        build jar if missing, then serve
  docs/                                  PROGRESS, DECISIONS, PROJECT_CONTRACT, DESIGN_BRIEF,
                                         COPY_GLOSSARY, QA-CHECKLIST, IMPROVEMENT_LOG, hand-cases
  src/main/java/com/gateexpectations/
    cli/        Main, HTTP selfcheck, output formatting
    layout/     Airport, halls, piers, gates and walking distances
    model/      Aircraft types, airlines, cities, size classes
    scenario/   Scenario generator, presets, turns, disruption records
    sim/        Simulator, run result, metrics, replay log, validator
    score/      Scoring config, hassle components, auditor
    strategy/   Static, Greedy, DP, window solver, cost model
    web/        Javalin app, API service, run service, static handler
  src/main/resources/public/
    index.html
    favicon.svg
    css/
      app.css   one stylesheet: tokens, base, HUD, flip cards, scenes, day player, finale
    js/
      main.js   Start-up and wiring
      copy.js   Every user-facing string
      core.js   Config, API client, utilities and motion engine
      ui.js     HUD, split-flap board, cursor follower and helper characters
      scenes.js Hero, problem, airport map, brains, scoreboard and finale
      day.js    Day player, map tokens, gate board and live counters
    vendor/     gsap.min.js, ScrollTrigger.min.js, lenis.min.js, LICENSES.txt
    fonts/      Bowlby One + DM Mono woff2, LICENSES.txt
  src/test/                                absent by design (no test framework; selfchecks live in src/main/java/cli)
```

## Prerequisites

- Java 21 or newer. Verified on this machine: Java 26.0.1 runtime and 26.0.1 compiler; the build pins `--release 21`.
- No standalone Maven needed: Maven Wrapper 3.10.3 (`./mvnw` or `.\mvnw.cmd`) is included and was verified with Apache Maven 3.10.3.
- A modern browser with ES modules, CSS custom properties and `createElementNS`. Tested in headless Microsoft Edge via the DevTools protocol.
- Node.js is optional (only used in this session for one-off `node --check` syntax checks and a headless smoke script; the app does not need it).

## Build and run

Bash (Git Bash, Linux, macOS):

```bash
cd gate-expectations
./mvnw -q -B package
java -jar target/gate-expectations.jar serve --port 8098
# open http://127.0.0.1:8098/
```

PowerShell (Windows):

```powershell
cd gate-expectations
.\mvnw.cmd -q -B package
java -jar target\gate-expectations.jar serve --port 8098
# open http://127.0.0.1:8098/
```

On Windows you can also double-click `start.bat` in the project folder. It builds the jar if it is missing, starts the server on port 8098 and opens the page in your default browser.

Or run the helper scripts (they build the jar if it is missing and pass extra arguments to `serve`):

```bash
./scripts/run.sh --port 8098
```

```powershell
.\scripts\run.ps1 --port 8098
```

Selfchecks:

```bash
java -jar target/gate-expectations.jar selfcheck --quick
java -jar target/gate-expectations.jar selfcheck --http
```

## CLI reference

Every command prints to standard output; errors print one `error:` line and exit non-zero.

| Command | Use |
| --- | --- |
| `show-airport` | Print the airport layout, gates, sizes, international flags and hand-checked walking distances. |
| `scenario-info --preset P [--seed S]` | Print statistics for one generated day (lateness, passengers, links, disruptions, overlaps). |
| `run --preset P --seed S --strategy static\|greedy\|dp\|all` | Simulate one day and print metrics, per-turn results and replan summary; `all` runs the three strategies. |
| `compare --preset P [--seed S]` | Compare Static, Greedy and DP on the same day (component table, totals, person-days, winner, margins, moments). |
| `replay --preset P --strategy static\|greedy\|dp [--seed S] [--lines N]` | Print the replay log lines for a day (optionally truncated). |
| `selfcheck [--quick]` | Run the built-in correctness checks (hand cases, audit, validator, determinism, no-peeking, DP vs brute force, HTTP suite with `--http`). |
| `serve [--port N]` | Serve the front end and API on localhost. |

Preset ids: `calm-tuesday`, `thunderstorm-thursday`, `holiday-friday`, `foggy-morning`, `gate-outage-chaos`. Strategies: `static`, `greedy`, `dp`. Seeds: integer 0..999999.

## API reference

Full request/response contract and error envelope: `docs/PROJECT_CONTRACT.md`. All responses use `{"ok":true,"data":...}` or `{"ok":false,"error":{code,message,details}}`.

```bash
curl http://127.0.0.1:8098/api/meta
curl http://127.0.0.1:8098/api/airport
curl "http://127.0.0.1:8098/api/scenarios/thunderstorm-thursday?seed=202"
curl http://127.0.0.1:8098/api/runs/thunderstorm-thursday/202/dp
curl http://127.0.0.1:8098/api/compare/thunderstorm-thursday/202
```

- `GET /api/meta` - presets, strategies, limits, weights.
- `GET /api/airport` - halls, walkways, gates, links, gate-to-gate matrix, remote rules, size rules.
- `GET /api/scenarios/{preset}?seed=` - public schedule and disruptions for a generated day.
- `GET /api/runs/{preset}/{seed}/{strategy}` - turns, links, replans, occupancy, metrics, timings.
- `GET /api/compare/{preset}/{seed}` - summaries, winner, margins, moments.
- `GET /` and static assets from `public/`.

## UI tour

1. **Preloader and HUD.** A mini split-flap board flips "Loading your airport" while the real meta, airport and default compare requests load (at most 1.2 seconds, skippable, off in calm mode). A fixed boarding-pass strip shows passenger, flight, scene number, seat time and hassle points. A fixed mini split-flap board counts late planes, planes waiting for a gate and gates rearranged. A fixed scene sticker sits at the top right. A calm-mode toggle sits above the strip. A visually hidden live summary mirrors the HUD.
2. **Hero.** Split-flap "GATE / EXPECTATIONS" fit edge to edge, tagline, subline built from real meta counts, a ticket strip of flights on a stormy Thursday (all made up) and a note that the airport and days are made up. Scrolling scrubs the letters apart, draws a dotted path with a small paper plane, then cuts to the next scene with a circular reveal. Decorative elements are marked in code comments.
3. **The problem.** A Gantt day plan from the real morning plan: a start cue ("Scroll to play the morning plan") shows until the chart begins, then bars appear gate by gate, the storm band sweeps over real storm hours, bars slide to real late times, clash bars turn alarm red and the counter counts the real number of clashes. The chart plays when it enters the screen and its time axis shows every four hours so labels never collide. Three helper characters introduce the cast.
4. **The airport.** Interactive map with three colour-coded buildings, walk links, a train link and 18 gate buttons laid out in two-column rows inside each building. On small screens the map keeps its full size and scrolls sideways, with a short hint under it. Hover, focus or click a gate for a speech bubble with real facts (size, international, metres and minutes to its entrance). Pick two gates to see the dotted walking path, a walking figure, real metres and minutes. A flip-card legend explains sizes, globe badge, train and parked-away planes, plus a "Why do some planes park away from the gates?" button. Escape closes an open gate bubble.
5. **Three brains.** Three flip cards for Plan-A Pam, Quick Quentin and Prof. Lookahead: character, name and one plain sentence on the front; three plain sentences, a real example from the day's compare moments, the real count of rearranged gates and a collapsed "More detail" block on the back. Cards drop onto a shelf with a bounce.
6. **Watch the day.** Five preset boarding passes with real flight counts and SVG weather icons, a "Surprise me" card with day number input, minus/plus buttons, "Use this day number", "Copy link to this day" and "Roll a new day number" (0..999999, shown as "day number N"; on desktop this card sits in one full-width strip under the five days), helper toggles with "All three", a reset button, side-by-side switch, loading board ("Getting the day ready...") and plain errors with Try again. The day player has Play/Pause, three speeds (1 hour = 6 s / 3 s / 1 s), a "Day time bar" with pins for storm/fog start, gate closure, swap, cancellation, missed flights and compare moments, and keyboard controls (Space, Left/Right 10 minutes, Home/End). The map panel shows glide tokens, waiting queue wobble, late and wait pills, bus icons, closed-gate tape and gate-move arrows; clicking a plane token highlights its gate-board row. The gate board has 19 rows (18 gates plus "Parked away from the gates"), with room for the full label, growing bars and a now line. "What happened" lists plain sentences with icon stickers; click a line to jump to that moment. It has throttled screen-reader announcements and a diff note for the second helper in side-by-side mode. "Numbers so far" has eight live counters (the last is "Hassle points"). Rendering pauses offscreen and when the tab is hidden. Calm mode jumps instead of gliding.
7. **Who coped best?** Three boarding-pass cards with character, hassle points (counted up) and a BEST DAY / OK DAY / ROUGH DAY stamp, a verdict sentence computed from the real compare winner and margins, five scaled comparison bars (total walking, waiting for a gate, missed next flights, bus riders, gate changes), a "How are hassle points counted?" explanation, a "More detail" block with the counting rules from `/api/meta`, and a "Try a new day number" button.
8. **How it works and credits.** Four flip cards ("Why it's hard", "The three ways", "What is made up", "Try it yourself" with a random-day button) sharing one flip hint above the row, a giant outlined split-flap reprise, a "Fly again" button back to the hero, credits (GSAP 3.15.1 + ScrollTrigger, Lenis 1.3.31, Bowlby One, DM Mono, license notes), the source line and "Educational project. Not real flight data."

**Flip cards** follow one rule everywhere: on desktop a static outer wrapper flips an inner element on `:hover` and `:focus-within`; touch/click toggles and keeps the card flipped; `aria-expanded` stays in sync; Enter/Space toggles keyboard-focused cards; calm mode and prefers-reduced-motion crossfade the two real text faces instead of rotating. `docs/COPY_GLOSSARY.md` keeps wording consistent; technical names appear only in "More detail" blocks or small secondary lines.

**Keyboard map:** skip link to the day player; Tab reaches preset cards, day number input and step buttons, copy-link and reset buttons, helper toggles, "All three", side-by-side toggle, player, speed buttons, time bar slider, pins, clickable story lines, gate board bars, flip cards, info buttons, "More detail" summaries and action buttons. Visible focus outlines on every interactive element. Gates on the airport map are buttons in A1..C4 order (Enter/Space).

**Credits and licenses:** GSAP 3.15.1 and ScrollTrigger (GSAP Standard license), Lenis 1.3.31 (MIT), Bowlby One (SIL OFL 1.1), DM Mono (SIL OFL 1.1). License notes live in `public/vendor/LICENSES.txt` and `public/fonts/LICENSES.txt`.

## Limitations

- The airport, airlines, flight numbers and days are fictional.
- The data is plausible but not calibrated to real airports or measured flight data.
- Each plane visits once. There are no aircraft rotation chains linking an inbound plane to a later outbound flight.
- There are no crew limits or baggage limits.
- Outbound flights never wait for connecting passengers; a missed next flight is scored as a penalty instead.
- The DP strategy is exact only inside its rolling window (6 flights, up to 5 gates plus remote under a 400,000-state budget), not for the whole day.
- The simulation is deterministic per preset and seed; "Surprise me" changes only the seed.
- The front end is one stylesheet plus six flat JavaScript modules; the JavaScript is minified (variable names shortened) to meet the 190 KB app budget, and `/*! Decorative ... */` comments are preserved.

## Known rough edges

Taken from the low-severity items in `docs/IMPROVEMENT_LOG.md`:

- Each scoreboard rebuild creates a small new GSAP media context for the bar reveal; harmless at normal use.
- "What happened" screen-reader announcements are limited to one every 3 real seconds, not 3 simulated seconds.
- Plane tokens glide for 0.9 s, so at the fastest speed they can trail behind the clock between rests; in calm mode they jump exactly.
- Text-fitting observers on the hero and finale lines live for the whole page.
- Only the last day choice is saved in browser storage. The page does not keep a list of days you tried.

Release checksum: `sha256sum dist/gate-expectations-1.0.0.zip` (PowerShell: `Get-FileHash dist\gate-expectations-1.0.0.zip -Algorithm SHA256`).

## Verified vs NOT verified

**Verified on this build:**
- `./mvnw -q -B package` exits 0; `selfcheck --http` reports `40 passed, 0 failed`; `selfcheck --quick` reports `15 passed, 0 failed`.
- All six JS modules pass `node --check` as ES modules; every import resolves to a local flat module (`./copy.js`, `./core.js`, `./ui.js`, `./scenes.js`, `./day.js`).
- Every asset referenced by `index.html`, CSS `url()` and JS imports returns 200 (17 static URLs checked against the running server, including all six JS modules, `css/app.css`, fonts and vendor scripts); the five API endpoints are covered by `selfcheck --http`.
- Code greps are clean: no `innerHTML`/`outerHTML`/`insertAdjacentHTML`/`eval(`/`new Function`/`document.write`, no `console.log`, no inline `style=""`, no `http://`/`https://` literals in app JS or CSS.
- Banned-term grep over `index.html`, `js/copy.js`, `js/ui.js`, `js/scenes.js`, `js/day.js` and `js/main.js` is clean (0 matches).
- Flip-card hover/focus-within rules and reduced-motion/calm crossfade rules exist in `css/app.css`.
- Size report: app JS+CSS 185,206 bytes (budget 190 KB = 194,560 bytes); whole `public/` 382,184 bytes (budget 1.4 MB).
- Headless Playwright review (existing Microsoft Edge, no install) at 1440x900, 768x900, 390x844 and 2560x1400: 0 console/page errors, 0 failed requests and 0 horizontal page overflow. On desktop and mobile the airport map showed 18 gate buttons with 0 overlaps (50-64 px buttons, 26 px gate labels); the mobile map kept a 660 px inner width inside a 367 px sideways scroller with a swipe hint; the legend stayed light (cream background, dark text) after scrolling away and back; choosing A1 and C4 showed the real walk result; the mobile hero title fit its 359 px line; the mobile chart showed 5 time labels with 0 overlaps; all 19 gate-board labels were unclipped; the desktop "Surprise me" card was one 121 px strip; the four finale cards were 224 px tall with one shared hint; and the cursor follower hid over the Play/Pause button so "Pause" was unobstructed. Play started the day clock and the button label changed to Pause; all seven scene sections rendered.
- Five-preset compare table and 15-seed comparison figures match command output / `docs/PROGRESS.md`.

**NOT verified:**
- Frame rate and smoothness on real devices; animation performance under CPU load.
- Real touch swiping of the wide airport map and touch tapping of flip cards; the map was checked by clicking gates and measuring the scroll range in a desktop-emulated viewport.
- Keyboard-only full-page run, OS reduced-motion setting, `?calm=1` in a normal browser and screen-reader announcements.
- Every flip-card hover, every preset's day-map contents, side-by-side visual sync, and theme transitions in all scenes beyond the problem-to-airport scroll check.
- The full `selfcheck` (non-quick, non-http) was not rerun in this session; its `15 passed, 0 failed` line is from the recorded Prompt 2 run in `docs/PROGRESS.md`.
- A manual run of every QA item in `docs/QA-CHECKLIST.md` in a normal browser.

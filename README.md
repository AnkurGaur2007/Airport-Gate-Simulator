# Gate Expectations

An airport-day simulator that asks one question: when planes run late, which way of choosing gates copes best? It runs the same day three times - once with a plan made in the morning, once with a rule that grabs the closest free gate, and once with a method that looks a few flights ahead - then shows the day as an interactive story.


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

## The three strategies

- **Static (Plan-A Pam)** plans every flight at minute 0 from scheduled times and keeps the plan. It only repairs an assignment when a rule forces it (closed gate, incompatible size, cancelled flight). It is the value-of-replanning baseline.
- **Greedy (Quick Quentin)** decides again at each replanning point. It picks the closest free compatible gate right now, with a simple cost rule, and chooses remote parking only when no compatible gate is predicted within 20 minutes (`greedyRemoteThresholdMinutes`).
- **DP (Prof. Lookahead)** decides again at each replanning point. At each point it solves a window of the next `W = 6` turns with up to `K = 5` candidate gates plus remote, under a budget of 400,000 states, and keeps the new plan only if the window cost improves. It is exact **inside the window** under the cost model and candidate set: every option in that window is searched by dynamic programming over (turn index, gate availability mask). The whole-day problem is NP-hard (it contains multi-machine interval scheduling with compatibility and walking costs), so the method limits itself to a small rolling window and a pruned candidate set; it is not a whole-day optimum. No scenario parameters or weights were tuned.


## Architecture

```mermaid
flowchart LR
  GEN[Scenario generator] --> SIM[Simulator]
  STR["Strategies: Static / Greedy / DP"] --> SIM
  SIM --> SCORE["Scoring, audit, validator, metrics"]
  SCORE --> API["Javalin HTTP API + CLI"]
  API --> UI["Static front end: HTML, CSS, ES modules, GSAP, ScrollTrigger, Lenis"]
```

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


**Credits and licenses:** GSAP 3.15.1 and ScrollTrigger (GSAP Standard license), Lenis 1.3.31 (MIT), Bowlby One (SIL OFL 1.1), DM Mono (SIL OFL 1.1). License notes live in `public/vendor/LICENSES.txt` and `public/fonts/LICENSES.txt`.

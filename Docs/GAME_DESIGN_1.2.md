# Stack & Blast 1.2 — shared design for iOS and Android

The rules engine in `StackAndBlast/Engine` + `StackAndBlast/Models` (Swift) is the reference.
The tests in `Tests/StackAndBlastCoreTests` are its specification. Both apps must behave the same.

## Principles
1. **Skill, not payment.** Nothing that affects a score can be bought. No in-app purchases.
2. **Ads are the only income**, so playing needs an internet connection.
3. **Never leave the player guessing.** No ad, no connection, no booster: say so.

## Modes
| Mode | Board | End | Boosters |
|---|---|---|---|
| Classic | 8, 9, 10 or 12 (setting, default 9) | no piece fits | yes |
| Blast Rush | always 9×9 | 90 s, +5 s per blast | yes |
| Daily Challenge | always 9×9, same pieces for everyone | 60 s, one attempt a day | none |
| Tutorial | lessons in `TutorialLessons.swift` | – | none |

- The clock stops while blasts animate and while paused.
- The Daily attempt is used up when it **starts**. A run interrupted by the system can be resumed.
- A Daily that crosses midnight counts for the day it started on.

## Blasts and chains
- A connected same-colour group of at least GOAL blocks blasts (goal rules: `GameConstants`).
- All groups of a step are cleared first, then neighbours are pushed one cell outward.
- **Chains:** after a blast, a group of **6 or more** containing a block that was just pushed blasts too.
- While dragging, the preview shows the blast, where neighbours will be pushed, and the chain length.

## Boosters (free, earned)
- A game starts with 1 Shuffle and 1 Undo.
- Each blast adds 1 charge, each chain blast 2. Every 4 charge gives the next booster: Bomb → Shuffle → Undo → …
- At most 3 of each. A full one is skipped. Undo also takes back charge earned by the undone move.
- Outside the Daily every new tray has at least one piece that fits.

## Coins
Earned by playing, missions, achievements, streaks and the Daily. **They only buy block skins.**

## Ads
| Placement | Type | When |
|---|---|---|
| Continue | rewarded | Classic game over, once per game: place a 6×6 bomb and play on |
| Double coins | rewarded | any game over with coins, once per game. Never changes the score |
| Daily bonus | rewarded | menu, once a day, 50 coins |
| Between games | interstitial | leaving a finished game (play again, menu, quit, restart) |

Interstitial pacing (`AdPacing`): never after a player's very first game; at least 60 s after any other
full-screen ad; and then when 2 games were finished, or 3 minutes passed, since the last one.
Never during play. Players who bought "Remove Ads" in an earlier version never see interstitials.

Rewarded buttons are always visible. If no ad is ready, wait up to 6 s with a "Loading ad…" overlay, then
show: "No ad available right now. Please try again in a moment." Failed loads retry after 5, 10, 20 … max 300 s.
Loaded ads expire after 1 hour.

Consent: Google UMP on every launch, before ads load; "Privacy choices" in Settings when required.
In the EEA/UK analytics only runs if the player consented to TCF purpose 1.

## Online only
No connection for 2 seconds → pause a running game and cover the screen with
"You're offline — Stack & Blast is free thanks to ads, so it needs an internet connection. Your game is saved."
It disappears by itself when the connection returns. No progress is ever lost.

## Rating prompt
The platform's own dialog (StoreKit / Play In-App Review), asked **once ever**: from the 3rd finished game at a
happy moment (new best, gold medal), at the latest after the 6th. No rewards, no custom pre-prompt.

## Save and resume
The running game is saved after every move and when the app goes to the background, one slot per mode.
Quitting Classic keeps the save (menu shows CONTINUE). Quitting Blast Rush or the Daily ends the run.

## Scores
- Personal bests per mode; Classic has one per board size.
- Leaderboards: `classic_highscore` (9×9), `classic_highscore_8`, `classic_highscore_10`, `classic_highscore_12`,
  `blast_rush_highscore`, `daily_challenge_highscore`. Unsent scores are kept and sent later.
- Playing on after a continue or undo must update the best score even if the player then quits.
- Daily Challenge streak: consecutive days played. Optional reminder notification (off until the player turns it on).

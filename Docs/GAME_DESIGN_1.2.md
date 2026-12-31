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

## Boosters (free, the same for everyone)
- Classic and Blast Rush start with 1 Bomb, 1 Shuffle and 1 Undo. **Nothing refills them.**
- Until 1.2.0 on Android they were earned by blasting (chains counted double). In simulated games an expert then
  never lost in 16 of 40 games (stopped at 1000 pieces). With the fixed kit that is 0 of 60, and experts still last
  three times as long as casual players (median 181 and 61 pieces).
- Outside the Daily every new tray has at least one piece that fits.

## XP and levels
XP comes from playing, missions, achievements, streaks and the Daily. It is never spent, and levels never change a
score: **they only unlock block skins.** Total XP for level L: 100·(L−1) + 25·(L−1)·(L−2) (L2 = 100, L5 = 700, L10 = 2700).

Until 1.2 there were coins. Old coins become XP once: `max(balance, earned) + balance`, so unspent coins count twice.
Skins bought with coins stay unlocked.

## Leaderboards
Game Center on iOS, Play Games on Android; the two do not share scores. Six boards each: Classic 8, 9, 10 and 12,
Blast Rush and Daily Challenge. Scores made without a connection or sign-in are sent later. Personal bests from Android
1.2.0 are not sent, because boosters were nearly unlimited then.

## Ads
| Placement | Type | When |
|---|---|---|
| Continue | rewarded | Classic game over, once per game: place a 6×6 bomb and play on |
| Double XP | rewarded | any game over with XP, once per game. Never changes the score |
| Daily bonus | rewarded | menu, once a day, 50 XP |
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

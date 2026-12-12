# Decision Log Logistics
_This documentation details the planning decomposition of the CS18000, Project 5 iteration._
## Integration Decisions
`Developer-written decisions for the project.`
1. This following project was written with the aid of agentic AI, under oversight from Ashrith Ponna.
2. The extra feature chosen pertains to power-ups, where a client walks over a sprite, generated from enemy deaths (at random), or randomly across the generated map; power-ups are varied as there are three:
- [x] The logistics of the game are changed; with a lot more enemies spawning each wave, power-ups allow more and more points to be accumulated (for shop-based purchases later on) and further, more enemies to be killed effectively.
- [x] There are rule attributes that are able to be tested here. For instance, once a player collects a power-up sprite, that power-up isn't supposed to be apparent and collected. Secondly, power-ups cannot go indefinitely, so a time-check should be established to initiative relevant constraints. Lastly, it's ideal to ensure that power-ups, due to their unique nature, correspond to the right client effects and not incorrect attributions.
- [x] In the decomposition construction, more than one steps are invested towards this feature's implementation. For example, sprite animation and visibility should be prioritized, as well as the elements' behavior of disappearing when a client "collects" such a sprite (power-up). Additionally, power-up effects must apply to the client. An example would be "infinite ammo", where the client wouldn't have to reload at any point during the power-ups effect. Simultaneously, with 3 power-ups, other effects must be created and applied accordingly. Lastly, it is important to ensure that a time-constraint is placed on said power-ups in order to prevent unbalanced game experiences for the client.

With the three aforementioned ideas of **changed game logistics, applicable rule trials, and the investment of multiple steps towards the added feature** being applicable, by definition, the chosen twist is the right size for the project and its context. 

## Projected Decomposition Log 
`The entries below are representative and reflective of the predicted course of development for the project.`
| Step Iteration | Implementation | Oracle Methodology|
| :-- | :-- | :-- |
| #1 | Map Rendering | Eyes (viewing the window) |
| #2 | Basic Player Controls | Eyes/Run (clicking inputs and viewing screen) | 
| #3 | Creating Client Sprite (w/anims) | Eyes/Run (viewing sprite and animations in window and via inputs) |
| #4 | Creating Weapon Sprites (w/anims + reload abilities) | Eyes/Clicks (viewing sprites and animations in window and via inputs) 
| #5 | Adding Weapon Chest Sprites (w/anims) | Eyes/Clicks (viewing sprites and animations in window and via inputs)
| #6 | Adding Wave System | Eyes/Time (more and more zombie hordes each wave; indicative of difficulty increases-viewed on window and during gameplay)
| #7 | Adding Time System | Eyes/Time (visibility decreases in the night, which is when waves occur-viewed on window and during gameplay)
| #8 | Adding Boundaries | Eyes/Inputs (collision prevention viewed on window and via client sprite movement)
| #9 | Creating Enemy Sprites (2 Types) | Eyes/Inputs (viewing enemy sprites on screen and via attacks from them to client sprite)
| #10 | Adding Coin Sprites (w/anims) | Eyes/Movement (coin collection viewed on window via collected based on input and sprite disappearance)
| #11 | Adding Shop Sprite (w/dialogue + anims) | Eyes/Movement (shop viewed on window via interaction based on inputs)
| #12 | Adding Weapon UI (w/image swapping updates) | Eyes (UI viewed on window, especially relevant changes)
| #13 | Adding Death Occurrence + Restart Screen| Eyes (visual indicators and death screen viewed on screen)
| #14 | Adding Title Screen | Eyes (visual observation of opening screen on window)
| #15 | Adding Additional UI (Coin, Health, and Time) | Eyes (UI viewed on window, especially relevant changes)
| #16 | Adding Power-Up Sprite (w/anims) | Eyes/Run (disappearance of sprites indicate power-up collection; this is based off of visibility of window and sprite movement)
| #17 | Adding QoL Finalities (sound effects + music) | Ears (music and auditory indicators are apparent to the client during relevant moments)
| #17 | Activating Power-Ups | Eyes/Experience (power-up effects alter gameplay, which is visible in window and during gameplay)
| #18 | Adding Time Constraint (to power-ups) | Eyes/Time/Experience (power-up effects are viewed on screen and when they are removed by visual indicators; after a certain amount of time, the effect experience, and during the experience, this is seen.

## Tour Log
`The entries below are representative of where the requirements for the project are actually located.`
| Requirement | Location |
| :-- | :-- | 
| Title Screen | Initial Window (viewed at the beginning) |
| Win/Lose System | Progression (player will get hit by zombies and die, or progress through waves and win) |
| Restarting | Death Screen (button to prompt for a restart after death) |
| Status Elements | UI (can be seen during wave progression) |
| Player Controls | Wave Progression (inputs move the character accordingly based on direction) |
| Opponents | Wave Progression (based on waves, enemies spawn, a zombie and a mutated variant; zombies have melee hits, mutated variants have projectiles) |
| Three External Factors | Progression (player can parry attacks ('F'), collect coins, and additionally encounter an invisible map border) |
| Three Rounds | Progression (player encounters zombies in wave one, mutated variants in wave 2, and a combination in wave 3, with difficulty increasing by enemy count) | 
| Sprite Integration | Visibility/Progression (on the screen, the main character, and all relevant enemies and their attacks are portrayed as animated sprites) |
| Animation Occurrence | Visibility/Progression (all enemies in each wave have movement animations, in addition to the main character; additionally, attacks are animated) |
| Skipping Technicality | Visibility (on the window, during wave progression, buttons to skip to corresponding waves can be viewed and clicked accordingly) |
| Code | Visibility/Analysis (unit tests are visible in the codebase, with ending file names matching "__Test.java") |

## Asset Credits TODO


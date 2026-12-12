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
| #7 | Adding Time System | Eyes/Time (dependent on waves, which is differentiated based on enemy types)
| #8 | Adding Boundaries | Eyes/Inputs (collision prevention viewed on window and via client sprite movement)
| #9 | Creating Enemy Sprites (2 Types) | Eyes/Inputs (viewing enemy sprites on screen and via attacks from them to client sprite)
| #10 | Adding Coin Sprites (w/anims) | Eyes/Movement (coin collection viewed on window via collected based on input and sprite disappearance)
| #11 | Adding Weapon UI (w/image swapping updates) | Eyes (UI viewed on window, especially relevant changes)
| #12 | Adding Death Occurrence + Restart Screen| Eyes (visual indicators and death screen viewed on screen)
| #13 | Adding Title Screen | Eyes (visual observation of opening screen on window)
| #14 | Adding Additional UI (Coin, Health, and Time) | Eyes (UI viewed on window, especially relevant changes)
| #15 | Adding Power-Up Sprite (w/anims) | Eyes/Run (disappearance of sprites indicate power-up collection; this is based off of visibility of window and sprite movement)
| #16 (COMING SOON) | Adding QoL Finalities (sound effects + music) | Ears (music and auditory indicators are apparent to the client during relevant moments)
| #17 | Activating Power-Ups | Eyes/Experience (power-up effects alter gameplay, which is visible in window and during gameplay)
| #18 | Adding Time Constraint (to power-ups) | Eyes/Time/Experience (power-up effects are viewed on screen and when they are removed by visual indicators; after a certain amount of time, the effect experience, and during the experience, this is seen.

## Tour Log
`The entries below are representative of where the requirements for the project are actually located.`
| Requirement | Location |
| :-- | :-- | 
| Title Screen | Initial Window (viewed at the beginning) |
| Win/Lose System | Progression (player will get hit by zombies and die, or progress through waves and win) |
| Restarting | Death Screen (button to prompt for a restart after death; there's a mini-game where you click a heart to revive) |
| Status Elements | UI (can be seen during wave progression; coins and health bar) |
| Player Controls | Wave Progression (inputs move the character accordingly based on direction) |
| Opponents | Wave Progression (based on waves, enemies spawn, a zombie, witch, and final boss; zombies have melee hits, witches can spawn zombies and shoot projectiles, and the boss can do several projectiles and reference witch powers) |
| Three External Factors | Progression (player can parry attacks ('F'), collect coins, and additionally encounter an invisible map border) |
| Three Rounds | Progression (player encounters zombies in wave one, witches in wave two, and a combination in wave three, in addition to a final boss, with difficulty increasing by enemy count and enemy powers) | 
| Sprite Integration | Visibility/Progression (on the screen, the main character, and all relevant enemies and their attacks are portrayed as animated sprites) |
| Animation Occurrence | Visibility/Progression (all enemies in each wave have movement animations, in addition to the main character; additionally, attacks are animated) |
| (TWIST) Power-Ups | Visibility/Progression (power-ups acquired from wave two onwards by killing enemies; power-ups acquired via random map spawn in wave three)
| Skipping Technicality | Visibility (on the window, during wave progression, buttons to skip to corresponding waves can be viewed and clicked accordingly) |
| Code | Visibility/Analysis (unit tests are visible in the codebase, with ending file names matching "__Test.java") |

## Agentic AI Entry Prompt Evaluation
`The entries below are representative of prompt inputs and corresponding evaluations about those inquiries.`
| Prompt | Results | Verification Method | Issues |
| :-- | :-- | :-- | :-- |
| "Based on '01_survivor_safehouse_furnished_2x', there is a background hue that has text on the very top left of the screen, are you able to, by erasing or covering that text with a square, match the background color of the image and hide the text on the top left corner of the background?" | After opening the window, the text was still seen, with no visible attempts to cover the text up accordingly, in context of the window. Attempts to block out the text were made. This diff was REJECTED; however, for the second diff, the model was reprompted to just change the background of the entire map in the image to black, this was ACCEPTED, as the black recolor overlayed the text (created with `blackenBackground()`), line 5069. | After opening up the basic map, with `java Main.java`, the map was loaded, and a black background, that overlayed over the text itself was viewed. The agent reported a success. | Due to a knowledge-gap, the AI wasn't able to effectively isolate and determine the location of "text in the upper left of the background image"; thus, it was happening a hard time isolating the target element. It wasn't able to create a method; however, with `blackenBackground()`, it accounted for all element in the background of the primary map, erasing them. This success was seen during a re-run of the program, where the text wasn't visible anymore. |
| "Hey, I added a sprite in the workspace directory, but it's a little complicated, with a CC0 license, it's kind of broken up into a top portion and bottom portion, where the top portion has the upper part of the character moving directionally (with each row corresponding to different weapons, and each column corresponding to different directions). The bottom is the same as well; however, the first column is the death animation, and the corresponding rows from columns two onwards are walk animations and the columns after one are directions). This is envisioned as a grid, the top animations are contact_scientist_top.png and contact_scientist.png." | This initial diff was REJECTED as the model simply placed a random sprite image in the top .png file with a random sprite image in the bottom .png file; in the image, part of another sprite image was cropped. It seemed to just take a picture or cropped variant of the png files. For the second diff, with a new reiterated prompt emphasizing that rows and columns corresponded to different directionalities and fluent animations, the models successfully added a top sprite png animation, but the bottom was mis-aligned, with the model simply implementing a death animation. This diff was REJECTED. The third diff re-iterated that the first column of the bottom .png file was the death animation, with every other column corresponding to different directions of walking animations (supported by rows). This diff was ACCEPTED. The model created `ContactSheet.java` with methods  `build()` and `drawChecker()` to break a grid into different components to fully analyze each image in a sprite animation, in lines 32 and 107. | Ran `java Main.java` to see the window, and based on inputs like 'W', 'A', 'S', and 'D', the character successfully moved and accounted for directionality changes and additionally walk animations. In this instance, the agent had reported a success as melee animation were additionally accounted for, in terms of direction and movement. | There was a knowledge-gap and a spec-game in this instance as the AI model wasn't able to fully analyze a grid of sprite images, in representation of an animation, on an individual basis. It needed to create a separate class and corresponding method for full functionality. `ContactSheet.java`, `build()`, and `drawChecker()`. Additionally, in the initial spec, there wasn't enough emphasis put into the fact that the grid represented sprite animations, where images in each row/column, played a critical rule in terms of directionality variables and movement variables (in addition to melee attack variables). The third diff was accepted, as after a re-run, the player moved in accordance to directionality, melee attacks, and movement.

## Asset Credits TODO


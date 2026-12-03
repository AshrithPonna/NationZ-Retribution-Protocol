# Decision Log Logistics
_This documentation details the planning decomposition of the CS18000, Project 5 iteration._
## Integration Decisions
`Developer-written decisions for the project.`
1. This following project was written with the aid of agentic AI, under oversight from Ashrith Ponna.
2. The extra feature chosen pertains to power-ups, where a client walks over a sprite, generated from enemy deaths (at random), or randomly across the generated map; power-ups are varied as there are three.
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
| #4 | Creating Weapon Sprites (w/anims) | Eyes/Clicks (viewing sprites and animations in window and via inputs) 
| #5 | Adding Weapon Chest Sprites (w/anims) | Eyes/Clicks (viewing sprites and animations in window and via inputs) 
| #6 | Adding Wave System | Eyes/Time (more and more zombie hordes each wave; indicative of difficulty increases-viewed on window and during gameplay)
| #7 | Adding Time System | Eyes/Time (visibility decreases in the night, which is when waves occur-viewed on window and during gameplay)
| #8 | Adding Boundaries | Eyes/Inputs (collision prevention viewed on window and via client sprite movement)
| #9 | Creating Enemy Sprites | Eyes/Inputs (viewing enemy sprites on screen and via attacks from them to client sprite)
| #10 |

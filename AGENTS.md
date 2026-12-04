# AGENTS.md

attribution: off

Java Swing coursework game (CT2110). Build and run steps are in the README.

- the game loop in `InvadersApplication.run()` owns all game state. key and mouse listeners run on the swing EDT and must only set request flags, never touch `bullets`, `aliens` or money directly
- README is the user-facing doc. keep its numbers (costs, speeds, caps) in sync with the code

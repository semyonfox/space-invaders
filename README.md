# Space Invaders

full space invaders game with wave progression, boss fights, and an upgrade economy. built with Java Swing.

> CT2110 Media Programming — University of Galway

## features

- **wave system** — alien health and speed scale each wave. speed increases 30% per wave (capped at 25 px/frame)
- **boss fights** — every 5 waves, a boss alien spawns with 1.5-3x health multiplier and a visible health bar
- **8 upgrades** — money, damage, multishot, fire rate, speed, piercing, max health, heal. costs scale per level with diminishing returns
- **combat** — spacebar to shoot, collision cooldown prevents instant death, piercing bullets can hit 2 aliens with damage retention
- **OOP architecture** — Sprite2D base class with Alien, Spaceship, and PlayerBullet subclasses demonstrating inheritance and polymorphism

## controls

| key | action |
|-----|--------|
| arrow keys / WASD | move left/right |
| spacebar | shoot |
| mouse click | purchase upgrades |

## running

run from the repo root, because the game loads sprites from `./sprites`:

```bash
javac -d out src/*.java
java -cp out InvadersApplication
```

## architecture

- `Sprite2D` — base class: position, velocity, animated rendering (frame-based image alternation)
- `Alien` — extends Sprite2D: horizontal movement, direction reversal, health/damage system, boss flag
- `Spaceship` — extends Sprite2D: player-controlled with boundary clamping
- `PlayerBullet` — extends Sprite2D: upward movement, piercing mechanics, damage tracking
- `InvadersApplication` — game loop, rendering (double-buffered), input handling, wave/upgrade systems

## technical notes

- double buffering via BufferStrategy to eliminate flicker
- keyboard state flags for smooth continuous movement (vs. event-based which fires once)
- volatile boolean for thread-safe game loop termination
- input listeners on the swing thread only queue requests (start, fire, upgrade click). the game thread applies them, so it owns every collection it iterates
- upgrade costs use scaling formula: `baseCost * (1 + level * 0.5)` to prevent spam while keeping early upgrades accessible
- Iterator pattern for safe bullet removal during collision iteration

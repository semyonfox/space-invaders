import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.image.BufferStrategy;
import java.util.ArrayList;
import java.util.Iterator;

/**
 * space invaders game application
 * handles window setup, game loop, rendering, and input
 * 
 * demonstrates inheritance (alien and spaceship both extend sprite2d) and polymorphism
 * (each subclass overrides move() differently). game loop runs on its own thread to avoid
 * blocking the ui, uses double buffering to prevent flicker, and tracks keyboard state
 * instead of processing individual key events for smoother movement
 */
public class InvadersApplication extends JFrame implements Runnable, KeyListener, MouseListener {
	private static final int NUM_ALIENS = 15;
	private static final int BASE_PLAYER_SPEED = 7;
	private static final int ALIEN_INVASION_MARGIN = 20;
	private int playerSpeed = BASE_PLAYER_SPEED;

	// window dimensions detected at runtime so the game adapts to any screen size
	// better than hardcoding 800x600 since it works on different monitors
	private int windowWidth;
	private int windowHeight;

	// buffer strategy handles double buffering - renders to a hidden off-screen buffer
	// then displays it all at once. prevents flicker from seeing partial frames mid-render
	private BufferStrategy strategy;

	// using specific types (alien[], spaceship) instead of generic sprite2d[]
	// demonstrates polymorphism - each subclass overrides methods with unique behavior
	// the game doesn't need to know the specific type, just that they have move() and paint()
	private Alien[] aliens = new Alien[NUM_ALIENS];
	private Spaceship playerShip;
	private ArrayList<PlayerBullet> bullets;  // multiple bullets; using ArrayList over LinkedList because
	                                           // we iterate frequently but rarely insert in middle
	private Image bulletImage;  // cached for shootBullet() method
	// cached images for level restart (startNewGame) without reloading files
	private Image alienImage1;
	private Image alienImage2;
	private Image playerImage;

	// volatile ensures all threads see the most up-to-date value
	// the game loop thread checks this to know when to exit
	private volatile boolean running = true;
	private volatile boolean isGameInProgress = false;
	private volatile boolean isGameOver = false;

	// keyboard state flags - true when key is currently held down
	// we use flags instead of processing events directly because keyboard events fire once
	// but game logic needs continuous motion while the key is held down
	private boolean leftPressed = false;
	private boolean rightPressed = false;

	// game tracking
	private int score = 0;  // always +1 per kill (simple, never changes)
	private int money = 0;  // separate currency for upgrades
	private static final int MONEY_PER_KILL = 1;  // configurable base rate
	private int moneyPerKill = MONEY_PER_KILL;  // current rate after upgrades; increases with upgrades
	private int waveNum = 1;  // tracks current wave for difficulty scaling
	private int waveStartFrame = 0;  // counts frames after wave starts; show "WAVE N!" for 100 frames

	// health system with collision cooldown
	private int maxPlayerHealth = 1;  // starts at 1, upgradeable to higher max
	private int currentPlayerHealth = 1;  // current health
	private int lastCollisionFrame = -60;  // track last collision for cooldown
	private static final int COLLISION_COOLDOWN_FRAMES = 60;  // 1.2 seconds at 50fps
	private int currentGameFrame = 0;  // frame counter
	
	// combat system
	private int bulletDamage = 1;  // upgradeable bullet damage
	private int piercingLevel = 0;  // 0 = no pierce, 1-3 = damage reduction levels
	private Alien currentBoss = null;  // tracks the current boss alien for health bar rendering
	private int bossMaxHealth = 0;  // for boss health bar rendering (stores initial health)

	// upgrade box
	private UpgradeBox upgradeBox;
	private static final int UPGRADE_COST = 5;  // cost of money upgrade

	// shooting mechanics
	private long lastShotTime = 0;  // timestamp of last bullet fired
	private int shootingCooldownMs = 500;  // milliseconds between shots; lower = faster fire rate (upgradeable)
	private int multiShotCount = 1;  // number of bullets per shot (upgradeable)

	public InvadersApplication() {
		super("Space Invaders");
		setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
		setBackground(Color.BLACK);
		setResizable(false);

		// detect display resolution at runtime instead of hardcoding 800x600
		// makes the game work on any monitor without modification
		Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
		windowWidth = (int) screenSize.getWidth();
		windowHeight = (int) screenSize.getHeight();
		setSize(windowWidth, windowHeight);
		setExtendedState(JFrame.MAXIMIZED_BOTH);

		// load sprite images using path relative to project root
		// cache images as fields so startNewGame() can reuse them without file i/o
		String spritePath = System.getProperty("user.dir") + "/sprites/";
		
		// use MediaTracker to wait for images to fully load before continuing
		// ImageIcon.getImage() returns images that may not be loaded yet; MediaTracker ensures they load
		MediaTracker tracker = new MediaTracker(this);
		alienImage1 = new ImageIcon(spritePath + "alien_ship_1.png").getImage();
		alienImage2 = new ImageIcon(spritePath + "alien_ship_2.png").getImage();
		playerImage = new ImageIcon(spritePath + "player_ship.png").getImage();
		bulletImage = new ImageIcon(spritePath + "bullet.png").getImage();
		
		// register images with tracker and wait for them to load
		tracker.addImage(alienImage1, 0);
		tracker.addImage(alienImage2, 0);
		tracker.addImage(playerImage, 0);
		tracker.addImage(bulletImage, 0);
		
		try {
			tracker.waitForAll();  // block until all images are loaded
		} catch (InterruptedException e) {
			System.err.println("Image loading interrupted: " + e.getMessage());
		}

		// initialize bullets collection (reused between games)
		bullets = new ArrayList<>();

		// initialize empty aliens array; will be filled in startNewGame()
		// doing this now prevents null pointer exceptions if game loop accesses before player starts
		for (int i = 0; i < NUM_ALIENS; i++) {
			aliens[i] = null;
		}

		// upgrade box will be created in startNewGame() when window size is finalized
		// creating it here with getWidth/getHeight returns wrong values because window isn't fully initialized yet

		// register this window as the keyboard and mouse listener
		// now keypressed() and other events get called when keys/mouse interact
		addKeyListener(this);
		addMouseListener(this);
		setFocusable(true);

		setVisible(true);
		requestFocus();  // ensure keyboard focus starts on the window

		// start the game loop in a separate thread AFTER window is visible
		// running it on the main ui thread would block all ui updates and freeze the window
		// separate thread lets game logic run continuously while keeping the ui responsive
		Thread animationThread = new Thread(this);
		animationThread.start();
	}

	/**
	 * initialize or restart the game
	 * creates aliens in grid formation and resets player position
	 * called once on startup from constructor, then again each time player starts a new game from menu
	 * separating initialization into a method allows easy replay without object recreation
	 */
	private void startNewGame() {
		// Keep the loop out of the world while it is being rebuilt. Previously this was
		// flipped to true before playerShip and the alien grid existed, so the game
		// thread could start wave two from an empty array or collide with a null player.
		isGameInProgress = false;

		// A restart is a clean run, not a hidden carry-over of old upgrades or input.
		score = 0;
		money = 0;
		moneyPerKill = MONEY_PER_KILL;
		playerSpeed = BASE_PLAYER_SPEED;
		bulletDamage = 1;
		piercingLevel = 0;
		multiShotCount = 1;
		shootingCooldownMs = 500;
		maxPlayerHealth = 1;
		lastShotTime = 0;
		leftPressed = false;
		rightPressed = false;
		waveNum = 1;
		waveStartFrame = 0;
		currentGameFrame = 0;
		lastCollisionFrame = -COLLISION_COOLDOWN_FRAMES;
		currentPlayerHealth = maxPlayerHealth;
		currentBoss = null;
		bossMaxHealth = 0;
		isGameOver = false;

		// Create the upgrade UI after the window has a usable content size.
		int contentHeight = getContentPane().getHeight();
		int contentWidth = getContentPane().getWidth();
		upgradeBox = new UpgradeBox(contentWidth - 270, contentHeight / 2 - 100, 250, 200, UPGRADE_COST);

		int alienIndex = 0;
		int startX = 50;
		int startY = 50;
		int spacingX = 140;
		int spacingY = 70;

		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 5; col++) {
				if (aliens[alienIndex] == null) {
					aliens[alienIndex] = new Alien(alienImage1, alienImage2, windowWidth);
				}
				aliens[alienIndex].setPosition(startX + (col * spacingX), startY + (row * spacingY));
				aliens[alienIndex].setXSpeed(10);
				aliens[alienIndex].health = 1;
				aliens[alienIndex].isAlive = true;
				aliens[alienIndex].isBoss = false;
				alienIndex++;
			}
		}

		playerShip = new Spaceship(playerImage, windowWidth);
		playerShip.setPosition(windowWidth / 2.0 - (playerShip.imageWidth / 2.0), contentHeight - 150);
		bullets.clear();

		// Publish the fully initialized world to the game loop last.
		isGameInProgress = true;
	}

	private void endGame() {
		isGameInProgress = false;
		isGameOver = true;
		leftPressed = false;
		rightPressed = false;
	}

	/**
	 * initialize the next wave of aliens
	 * resets alien positions and increases their speed for difficulty scaling
	 * called automatically when all aliens are defeated
	 */
	private void startNewWave() {
		waveNum++;
		waveStartFrame = 0;  // reset frame counter to show "WAVE N!" banner
		currentBoss = null;  // clear previous boss reference

		// reset all aliens to the grid formation and mark them alive
		int alienIndex = 0;
		int startX = 50;
		int startY = 50;
		int spacingX = 140;
		int spacingY = 70;
		double speedMultiplier = 1.3;  // 30% faster each wave
		double maxSpeed = 25.0;  // cap speed to prevent collision detection failure

		// boss spawning: every 5 waves, spawn a boss alien in the center
		// boss health is randomized for variety: 1.5x to 3x the wave number
		boolean isBossWave = (waveNum % 5 == 0);

		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 5; col++) {
				// create alien if not already created
				if (aliens[alienIndex] == null) {
					aliens[alienIndex] = new Alien(alienImage1, alienImage2, windowWidth);
				}
				Alien alien = aliens[alienIndex];
				alien.isAlive = true;
				
				// boss mechanics: spawn a boss every 5 waves at center position
				if (isBossWave && row == 1 && col == 2) {
					// randomize boss health between 1.5x and 3x the wave number
					// creates variety and makes boss fights less predictable
					int minBossHealth = (int)(waveNum * 1.5);
					int maxBossHealth = (int)(waveNum * 3.0);
					int randomizedHealth = minBossHealth + (int)(Math.random() * (maxBossHealth - minBossHealth + 1));
					alien.health = randomizedHealth;
					alien.isBoss = true;
					currentBoss = alien;  // track boss for health bar rendering
					bossMaxHealth = randomizedHealth;  // store initial health for health bar display
				} else {
					alien.health = waveNum;  // normal aliens scale with wave number
					alien.isBoss = false;
				}
				
				alien.setPosition(
						startX + (col * spacingX),
						startY + (row * spacingY)
				);
				// increase speed by 30% each wave; cap at maxSpeed
				double newSpeed = 10 * Math.pow(speedMultiplier, waveNum - 1);
				alien.setXSpeed(Math.min(newSpeed, maxSpeed));
				alienIndex++;
			}
		}

		// clear bullets so player doesn't have leftover ammo advantage
		bullets.clear();
	}

	/**
	 * fire a bullet from the player's current position
	 * respects shooting cooldown (prevents spam); supports multishot with damage reduction
	 * multishot reduces damage to 60% per bullet as a balance trade-off
	 */
	private void shootBullet(Image bulletImage) {
		long currentTime = System.currentTimeMillis();
		// only allow shooting if cooldown has elapsed; enforces rate limiting
		if (currentTime - lastShotTime < shootingCooldownMs) {
			return;
		}
		lastShotTime = currentTime;

		// multishot fires multiple bullets in a spread pattern
		// center bullet goes straight up, others spread left/right for spray effect
		double centerX = playerShip.x + (playerShip.imageWidth / 2.0);
		
		// calculate damage per bullet (reduced for multishot as balance)
		int damagePerBullet = bulletDamage;
		if (multiShotCount > 1) {
			damagePerBullet = (int)(bulletDamage * 0.6);  // 60% damage per bullet when multishot
			if (damagePerBullet < 1) damagePerBullet = 1;  // minimum 1 damage
		}
		
		for (int i = 0; i < multiShotCount; i++) {
			PlayerBullet newBullet = new PlayerBullet(bulletImage, windowWidth);
			newBullet.damage = damagePerBullet;  // apply current bullet damage upgrade
			
			// spread bullets horizontally: center, -15, +15, -30, +30, etc.
			// gives player wider coverage without overwhelming the screen
			double offsetX = (i - (multiShotCount - 1) / 2.0) * 15;
			newBullet.setPosition(centerX + offsetX, playerShip.y - 10);
			bullets.add(newBullet);
		}
	}

	/**
	 * rectangle overlap collision detection
	 * checks if two sprites are touching in both x and y dimensions
	 * formula: rectangles overlap if they overlap in BOTH axes (not just one)
	 */
	private boolean checkCollision(Sprite2D s1, Sprite2D s2) {
		// horizontal overlap: either rect1 overlaps rect2's left edge, or vice versa
		boolean xOverlap = (s1.x < s2.x && s1.x + s1.imageWidth > s2.x) ||
		                    (s2.x < s1.x && s2.x + s2.imageWidth > s1.x);
		// vertical overlap: same logic for y dimension
		boolean yOverlap = (s1.y < s2.y && s1.y + s1.imageHeight > s2.y) ||
		                    (s2.y < s1.y && s2.y + s2.imageHeight > s1.y);
		// collision only if both dimensions overlap
		return xOverlap && yOverlap;
	}

	@Override
	public void run() {
		// initialize double buffering - must happen in run() not constructor
		// buffer strategy needs the native window "peer" which only gets created
		// after setvisible(true) completes. trying it in constructor throws an exception
		
		// retry buffer strategy creation with delays to ensure window peer is ready
		for (int attempts = 0; attempts < 5 && strategy == null; attempts++) {
			try {
				Thread.sleep(100);  // wait for window peer to fully initialize
				createBufferStrategy(2);  // 2-buffer system for double buffering
				strategy = getBufferStrategy();
			} catch (Exception e) {
				if (attempts == 4) {
					System.err.println("Failed to create buffer strategy after 5 attempts: " + e.getMessage());
					System.err.println("Falling back to standard rendering (may flicker)");
				}
			}
		}
		
		// main game loop - runs about 50 times per second (20ms per frame)
		// we render directly here instead of calling repaint() because repaint() queues
		// events on swing's event dispatch thread. if we queue faster than it processes,
		// the queue backs up causing massive cpu usage and lag. rendering directly avoids this
		//
		// stuttering investigation notes:
		// - fixed time step (20ms sleep) doesn't account for actual frame render time
		// - if one frame takes 25ms to render, we're already behind by 5ms
		// - no frame time measurement or compensation for slow frames
		// - consider: measure actual frame time, accumulate error, adjust next sleep accordingly
		while (running) {
			// gameplay logic only runs when game is active (not in menu)
			if (isGameInProgress) {
				waveStartFrame++;
				currentGameFrame++;  // for collision cooldown tracking
				// move all alive aliens and check if any hit the screen edge
				boolean hitEdge = false;
				for (Alien alien : aliens) {
					// only move aliens that are still alive; dead aliens stay frozen in place until wave reset
					// null check: alien might not be initialized yet
					if (alien != null && alien.isAlive) {
						alien.move();  // calls alien.move() which overrides the base sprite2d version
						// break as soon as we find one hitting the edge - all aliens move as a synchronized
						// unit so we only need to check until we find one. checking the rest is redundant
						if (alien.x < 0 || alien.x > windowWidth - alien.imageWidth) {
							hitEdge = true;
							break;
						}
					}
				}

				// if any alien hit an edge, reverse their direction and make them descend
				// creates the classic space invaders descent effect
				if (hitEdge) {
					for (Alien alien : aliens) {
						// null check: skip if not initialized
						if (alien == null) continue;
						// clamp position to bounds before reversing
						// at high speeds an alien might overshoot the boundary by several pixels
						// without clamping it would reverse while already past the edge causing
						// visible drift where it jumps back into view
						if (alien.x < 0) {
							alien.x = 0;
						} else if (alien.x > windowWidth - alien.imageWidth) {
							alien.x = windowWidth - alien.imageWidth;
						}
						alien.reverseDirection();
					}
				}

				// handle player spaceship movement from keyboard input
				// only move spaceship if it's been initialized (game has started)
				if (playerShip != null) {
					// we use boolean state flags instead of processing events directly because
					// keyboard events fire once when pressed, but game logic needs continuous motion
					// while the key is held down. keyboard listeners update flags, game loop reads them
					if (leftPressed) {
						playerShip.setXSpeed(-playerSpeed);
					} else if (rightPressed) {
						playerShip.setXSpeed(playerSpeed);
					} else {
						playerShip.setXSpeed(0);
					}
					playerShip.move();  // applies velocity with boundary clamping
				}

				// move all bullets and remove any that left the screen
				// using Iterator pattern instead of for-each because we need safe removal during iteration
				Iterator<PlayerBullet> bulletIterator = bullets.iterator();
				while (bulletIterator.hasNext()) {
					PlayerBullet b = bulletIterator.next();
					b.move();
					// remove bullets that went off-screen; avoids memory buildup from old bullets
					if (b.y < 0) {
						bulletIterator.remove();
					}
				}

				// collision detection with piercing support
				bulletIterator = bullets.iterator();
				while (bulletIterator.hasNext()) {
					PlayerBullet b = bulletIterator.next();
					for (Alien alien : aliens) {
						if (alien == null) continue;
						if (alien.isAlive && checkCollision(b, alien)) {
							boolean alienKilled = alien.takeDamage(b.damage);
							b.aliensHit++;
							
							if (alienKilled) {
								score++;
								money += moneyPerKill;
							}
							
							// piercing logic: bullet can hit max 2 aliens
							if (b.aliensHit >= PlayerBullet.MAX_PIERCE_COUNT || piercingLevel == 0) {
								bulletIterator.remove();
								break;
							} else {
								// apply damage reduction based on pierce level
								double damageRetention;
								if (piercingLevel == 1) {
									damageRetention = 0.5;  // 50%
								} else if (piercingLevel == 2) {
									damageRetention = 0.75;  // 75%
								} else {
									damageRetention = 1.0;  // 100%
								}
								b.damage = (int)(b.damage * damageRetention);
								if (b.damage < 1) b.damage = 1;
								// don't remove bullet, let it continue
							}
						}
					}
				}

				// Reaching the player line is a loss. This prevents aliens from
				// descending below the ship and travelling off-screen forever.
				boolean invadersReachedPlayer = false;
				if (playerShip != null) {
					for (Alien alien : aliens) {
						if (alien != null && alien.isAlive &&
								alien.y + alien.imageHeight >= playerShip.y - ALIEN_INVASION_MARGIN) {
							invadersReachedPlayer = true;
							break;
						}
					}
				}
				if (invadersReachedPlayer) {
					endGame();
				}

				// Collision detection with cooldown to prevent instant death.
				for (Alien alien : aliens) {
					if (alien == null) continue;
					if (playerShip != null && alien.isAlive && checkCollision(playerShip, alien)) {
						if (currentGameFrame - lastCollisionFrame >= COLLISION_COOLDOWN_FRAMES) {
							currentPlayerHealth--;
							lastCollisionFrame = currentGameFrame;
							if (currentPlayerHealth <= 0) {
								endGame();
							}
						}
						break;
					}
				}

				// Wave progression only occurs after a complete initialized wave is cleared.
				int livingAliens = 0;
				for (Alien alien : aliens) {
					if (alien != null && alien.isAlive) livingAliens++;
				}
				if (isGameInProgress && livingAliens == 0) {
					startNewWave();
				}
			}

			// render one complete frame using buffer strategy
			// clear background -> draw sprites/menu -> display buffer
			// 
			// note: if stuttering occurs, check if strategy.show() is blocking (waiting for vsync)
			// or if getdrawgraphics() is creating new graphics objects causing gc pressure
			if (strategy != null) {
				try {
					// get graphics context that draws to the hidden buffer (not screen)
					Graphics g = strategy.getDrawGraphics();
					if (g != null) {
						g.setColor(Color.BLACK);
						g.fillRect(0, 0, getWidth(), getHeight());
						
						if (isGameInProgress) {
							// draw gameplay screen
							for (Alien alien : aliens) {
								// null check: only render initialized, alive aliens
								if (alien != null && alien.isAlive) {
									alien.paint(g);
								}
							}
							// draw player spaceship if initialized
							if (playerShip != null) {
								playerShip.paint(g);
							}

							// draw all bullets
							for (PlayerBullet b : bullets) {
								b.paint(g);
							}

						// draw hud: score, money, wave, and health at top of screen
						g.setColor(Color.WHITE);
						g.setFont(new Font("Arial", Font.PLAIN, 16));
						g.drawString("SCORE: " + score, 20, 30);
						g.drawString("WAVE: " + waveNum, getWidth() / 2 - 40, 30);
						g.drawString("MONEY: $" + money, getWidth() - 150, 30);
						
						// draw health display
						g.setColor(Color.WHITE);
						g.setFont(new Font("Arial", Font.BOLD, 14));
						g.drawString("HEALTH: " + currentPlayerHealth + "/" + maxPlayerHealth, 20, 55);

						// draw boss health bar if boss is alive
						if (currentBoss != null && currentBoss.isAlive && bossMaxHealth > 0) {
							int bossHealthBarWidth = 200;
							int bossHealthBarHeight = 20;
							int bossHealthBarX = getWidth() / 2 - bossHealthBarWidth / 2;
							int bossHealthBarY = 70;
							
							// draw background (empty bar)
							g.setColor(new Color(100, 0, 0));  // dark red
							g.fillRect(bossHealthBarX, bossHealthBarY, bossHealthBarWidth, bossHealthBarHeight);
							
							// draw health (filled portion)
							int healthWidth = (int)((double)currentBoss.health / bossMaxHealth * bossHealthBarWidth);
							g.setColor(new Color(255, 0, 0));  // bright red
							g.fillRect(bossHealthBarX, bossHealthBarY, healthWidth, bossHealthBarHeight);
							
							// draw border
							g.setColor(Color.WHITE);
							g.drawRect(bossHealthBarX, bossHealthBarY, bossHealthBarWidth, bossHealthBarHeight);
							
							// draw label
							g.setFont(new Font("Arial", Font.BOLD, 12));
							g.setColor(Color.WHITE);
							g.drawString("BOSS HP: " + currentBoss.health + "/" + bossMaxHealth, bossHealthBarX, bossHealthBarY - 5);
						}

							// draw upgrade box (clickable area for purchasing upgrades)
							if (upgradeBox != null) {
								upgradeBox.paint(g);
							}

							// display "WAVE N!" banner for first 100 frames of new wave
							if (waveStartFrame < 100) {
								g.setColor(new Color(255, 255, 255, 200));  // semi-transparent white
								g.setFont(new Font("Arial", Font.BOLD, 64));
								// fade out effect: alpha decreases after frame 50
								int alpha = waveStartFrame < 50 ? 255 : (int)(255 * (1.0 - (waveStartFrame - 50) / 50.0));
								g.setColor(new Color(255, 255, 255, alpha));
								g.drawString("WAVE " + waveNum, getWidth() / 2 - 140, getHeight() / 2);
							}
						} else if (isGameOver) {
							// draw game over screen (player has already played)
							g.setColor(Color.WHITE);
							g.setFont(new Font("Arial", Font.BOLD, 48));
							g.drawString("GAME OVER", getWidth() / 2 - 200, getHeight() / 2 - 100);
							
							g.setFont(new Font("Arial", Font.PLAIN, 24));
							g.drawString("WAVE REACHED: " + waveNum, getWidth() / 2 - 160, getHeight() / 2 - 20);
							g.drawString("FINAL SCORE: " + score, getWidth() / 2 - 150, getHeight() / 2 + 20);
							g.drawString("MONEY EARNED: $" + money, getWidth() / 2 - 160, getHeight() / 2 + 60);
							
							g.setFont(new Font("Arial", Font.PLAIN, 20));
							g.drawString("Press any key to continue", getWidth() / 2 - 160, getHeight() / 2 + 130);
						} else {
							// draw menu screen with instructions (initial game start)
							g.setColor(Color.WHITE);
							g.setFont(new Font("Arial", Font.BOLD, 48));
							g.drawString("SPACE INVADERS", getWidth() / 2 - 250, getHeight() / 2 - 100);
							
							g.setFont(new Font("Arial", Font.PLAIN, 24));
							g.drawString("Press any key to start", getWidth() / 2 - 150, getHeight() / 2 + 50);
							g.drawString("Arrow Keys or WASD to move", getWidth() / 2 - 180, getHeight() / 2 + 100);
							g.drawString("Spacebar to shoot", getWidth() / 2 - 140, getHeight() / 2 + 150);
						}
						
						g.dispose();
					}
					// atomically display the completed buffer - user only sees complete frames
					strategy.show();
				} catch (Exception e) {
					System.err.println("Render error: " + e.getMessage());
				}
			} else {
				// fallback: if buffer strategy isn't ready yet, use repaint
				repaint();
			}

			// maintain consistent frame rate: 50 fps = 20ms per frame
			// sleep lets other threads run and prevents consuming 100% cpu
			// 
			// note: occasional stuttering observed - possible causes to investigate later:
			// - thread.sleep() isn't precise, can oversleep causing frame drops
			// - no delta time calculation, movement assumes constant 20ms per frame
			// - garbage collection pauses can cause stutters (creating new graphics objects each frame)
			// - swing event dispatch thread interference
			// potential fixes: use system.nanotime() for delta time, object pooling, or java.util.timer
			try {
				Thread.sleep(20);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	@Override
	public void paint(Graphics g) {
		// handles manual repaints triggered by swing (window resize, etc.)
		// main rendering happens in run() to avoid edt overload
		if (strategy != null) {
			try {
				Graphics bg = strategy.getDrawGraphics();
				if (bg != null) {
					bg.setColor(Color.BLACK);
					bg.fillRect(0, 0, getWidth(), getHeight());
					for (Alien alien : aliens) {
						// null check: only render initialized, alive aliens
						if (alien != null && alien.isAlive) {
							alien.paint(bg);
						}
					}
					// draw player spaceship if initialized
					if (playerShip != null) {
						playerShip.paint(bg);
					}

					// draw all bullets
					for (PlayerBullet b : bullets) {
						b.paint(bg);
					}
					bg.dispose();
				}
				strategy.show();
			} catch (Exception e) {
				// fallback: draw directly if buffer strategy fails
				g.setColor(Color.BLACK);
				g.fillRect(0, 0, getWidth(), getHeight());
				for (Alien alien : aliens) {
					// null check: only render initialized, alive aliens
					if (alien != null && alien.isAlive) {
						alien.paint(g);
					}
				}
				// draw player spaceship if initialized
				if (playerShip != null) {
					playerShip.paint(g);
				}

				// draw all bullets
				for (PlayerBullet b : bullets) {
					b.paint(g);
				}
			}
		}
	}

	@Override
	public void update(Graphics g) {
		// override update() to skip swing's default screen clearing behavior
		// we call paint() directly to control the entire rendering pipeline
		paint(g);
	}

	// keyboard event handlers - update the state flags that the game loop reads
	@Override
	public void keyPressed(KeyEvent e) {
		int code = e.getKeyCode();

		// if game hasn't started, any key press starts it; this replaces the need for a "start" button
		if (!isGameInProgress) {
			startNewGame();
			return;
		}

		// during gameplay, handle movement and shooting
		if (code == KeyEvent.VK_LEFT || code == KeyEvent.VK_A) {
			leftPressed = true;
		} else if (code == KeyEvent.VK_RIGHT || code == KeyEvent.VK_D) {
			rightPressed = true;
		} else if (code == KeyEvent.VK_SPACE) {
			// fire bullet on spacebar; immediate action (not a continuous state flag)
			shootBullet(bulletImage);
		}
	}

	@Override
	public void keyReleased(KeyEvent e) {
		int code = e.getKeyCode();
		if (code == KeyEvent.VK_LEFT || code == KeyEvent.VK_A) {
			leftPressed = false;
		} else if (code == KeyEvent.VK_RIGHT || code == KeyEvent.VK_D) {
			rightPressed = false;
		}
	}

	@Override
	public void keyTyped(KeyEvent e) {
		// not used but required by keylistener interface
	}

	@Override
	public void dispose() {
		running = false;
		super.dispose();
	}

	// mouse listener methods for upgrade box interaction
	@Override
	public void mouseClicked(MouseEvent e) {
		if (isGameInProgress && upgradeBox != null && upgradeBox.isClicked(e.getX(), e.getY())) {
			upgradeBox.handleClick(e.getX(), e.getY(), this);
		}
	}

	@Override
	public void mousePressed(MouseEvent e) {}

	@Override
	public void mouseReleased(MouseEvent e) {}

	@Override
	public void mouseEntered(MouseEvent e) {}

	@Override
	public void mouseExited(MouseEvent e) {}

	/**
	 * inner class representing a single upgrade type
	 * implements balanced upgrade system with scaling costs, level caps, and diminishing returns
	 * 
	 * design: most games use cost scaling to prevent spam and force strategic choices
	 * - early upgrades are cheap and accessible (drive progression)
	 * - mid/late upgrades are expensive (create meaningful decisions)
	 * - level caps prevent game-breaking (multishot max 3, speed capped, etc.)
	 */
	private class Upgrade {
		String name;
		int baseCost;  // cost of first level
		int maxLevel;  // upgrade stops working past this level
		int level;
		// function to apply the upgrade effect (called when purchased)
		java.util.function.Consumer<InvadersApplication> applyEffect;
		// function to generate description showing current and next level effect
		java.util.function.Function<Integer, String> getDescription;

		Upgrade(String name, int baseCost, int maxLevel, 
		        java.util.function.Consumer<InvadersApplication> effect,
		        java.util.function.Function<Integer, String> descriptionFunc) {
			this.name = name;
			this.baseCost = baseCost;
			this.maxLevel = maxLevel;
			this.level = 0;
			this.applyEffect = effect;
			this.getDescription = descriptionFunc;
		}

		/**
		 * calculate current cost using scaling formula
		 * cost increases each level: baseCost * (1 + level * 0.5)
		 * level 0: cost = baseCost
		 * level 1: cost = baseCost * 1.5
		 * level 2: cost = baseCost * 2.0
		 * this scaling prevents infinite spamming while keeping early upgrades accessible
		 */
		int getCurrentCost() {
			if (level >= maxLevel) {
				return 999;  // show high cost when maxed
			}
			return (int)Math.ceil(baseCost * (1 + level * 0.5));
		}

		/**
		 * attempt to purchase this upgrade; only charges money if affordable and not maxed
		 */
		void tryBuy(InvadersApplication game) {
			int cost = getCurrentCost();
			if (level < maxLevel && game.money >= cost) {
				game.money -= cost;
				this.level++;
				this.applyEffect.accept(game);  // apply the upgrade's effect immediately
			}
		}

		/**
		 * get string describing current level and next level benefit
		 * shows player exactly what they're upgrading and what it costs
		 */
		String getStatString() {
			if (level >= maxLevel) {
				return "MAX";
			}
			return getDescription.apply(level);
		}
	}

	/**
	 * inner class representing the upgrade menu UI
	 * displays multiple upgrades in a grid and handles clicks
	 * separated upgrades into distinct buttons so player can choose strategically
	 */
	private class UpgradeBox {
		int x, y, width, height;
		ArrayList<Upgrade> upgrades;
		int upgradesPerRow = 2;  // layout: 2 upgrades per row

		UpgradeBox(int x, int y, int width, int height, int cost) {
			this.x = x;
			this.y = y;
			this.width = width;
			this.height = height;
			this.upgrades = new ArrayList<>();

			// create upgrade buttons with balanced mechanics:
			// - cost scales per level (prevents spamming)
			// - level caps (prevents game-breaking)
			// - diminishing returns (each level feels earned)
			// - descriptions show current → next effect
			
			// MONEY UPGRADE: max level 4 (cap income to prevent runaway economy)
			// level 1: $1→$2 per kill, level 2: $2→$3, etc.
			// diminishing: each level gives +1 money (not compounding)
			upgrades.add(new Upgrade(
				"MONEY",
				15,
				4,
				(game) -> game.moneyPerKill += 1,
				(level) -> "$" + (1 + level) + "→" + (2 + level) + "/kill"
			));
			
			// FIRE RATE UPGRADE: max level 5 (tap into rapid-fire at high levels)
			// diminishing: 300→260→225→195→170→150ms (logarithmic scaling)
			// each level is slightly less improvement than the last (balance)
			upgrades.add(new Upgrade(
				"FIRE RATE",
				10,
				5,
				(game) -> game.shootingCooldownMs = (int)(game.shootingCooldownMs * 0.87),  // reduce by 13% each level
				(level) -> {
					int current = (int)(500 * Math.pow(0.87, level));
					int next = (int)(500 * Math.pow(0.87, level + 1));
					return current + "→" + next + "ms";
				}
			));
			
			// MULTISHOT UPGRADE: max level 2 (1→2→3 bullets)
			// It is expensive but now reachable in a normal early run.
			upgrades.add(new Upgrade("MULTISHOT", 1, 2,
				(game) -> game.multiShotCount = Math.min(3, game.multiShotCount + 1),
				(level) -> (1 + level) + "→" + (2 + level) + " bullets") {
				@Override
				int getCurrentCost() {
					if (level >= maxLevel) return 999;
					return level == 0 ? 35 : 70;
				}
			});
			
			// SPEED UPGRADE: max level 4 (movement is powerful, cap it)
			// level 1: 7→9 px/frame, level 2: 9→11, etc. (linear, capped at 15)
			// speed at max (15) is double the base (7), meaningful but not broken
			upgrades.add(new Upgrade(
				"SPEED",
				10,
				4,
				(game) -> game.playerSpeed = Math.min(15, game.playerSpeed + 2),
				(level) -> (7 + level * 2) + "→" + (9 + level * 2) + " px/f"
			));

			// BULLET DAMAGE UPGRADE: max level 999 (unlimited scaling for late-game bosses)
			upgrades.add(new Upgrade(
				"DAMAGE",
				12,
				999,
				(game) -> game.bulletDamage += 1,
				(level) -> (1 + level) + "→" + (2 + level) + " dmg"
			));
			
			// PIERCING UPGRADE: 3 levels with damage retention on second hit
			// level 1: 50% retention, level 2: 75%, level 3: 100% (full damage)
			upgrades.add(new Upgrade(
				"PIERCING",
				30,
				3,
				(game) -> game.piercingLevel++,
				(level) -> {
					if (level == 0) return "50% dmg 2nd hit";
					if (level == 1) return "75% dmg 2nd hit";
					return "100% dmg pierce";
				}
			));
			
			// MAX HEALTH UPGRADE: increases maximum health cap
			upgrades.add(new Upgrade(
				"MAX HEALTH",
				18,
				9,  // start at 1, max at 10
				(game) -> {
					game.maxPlayerHealth++;
					game.currentPlayerHealth = Math.min(game.maxPlayerHealth, game.currentPlayerHealth + 1);
				},
				(level) -> (1 + level) + "→" + (2 + level) + " max"
			));
			
			// HEAL UPGRADE: a cheap, predictable one-health recovery.
			upgrades.add(new Upgrade(
				"HEAL",
				10,
				999,  // unlimited but expensive
				(game) -> game.currentPlayerHealth = Math.min(game.maxPlayerHealth, game.currentPlayerHealth + 1),
				(level) -> "+1 HP") {
				@Override
				int getCurrentCost() {
					return 10;
				}
			});
		}

		/**
		 * check if click hits any upgrade button; returns which one if so
		 * upgrades are displayed in a 2x2 grid layout
		 */
		void handleClick(int clickX, int clickY, InvadersApplication game) {
			int buttonWidth = width / upgradesPerRow;
			int buttonHeight = height / ((upgrades.size() + upgradesPerRow - 1) / upgradesPerRow);

			for (int i = 0; i < upgrades.size(); i++) {
				int row = i / upgradesPerRow;
				int col = i % upgradesPerRow;
				int bx = x + (col * buttonWidth);
				int by = y + (row * buttonHeight);

				// check if click is within this upgrade button
				if (clickX >= bx && clickX < bx + buttonWidth && clickY >= by && clickY < by + buttonHeight) {
					upgrades.get(i).tryBuy(game);
					break;
				}
			}
		}

		boolean isClicked(int clickX, int clickY) {
			return clickX >= x && clickX < x + width && clickY >= y && clickY < y + height;
		}

		/**
		 * render all upgrades in a grid with their costs and levels
		 */
		void paint(Graphics g) {
			int buttonWidth = width / upgradesPerRow;
			int buttonHeight = height / ((upgrades.size() + upgradesPerRow - 1) / upgradesPerRow);

			for (int i = 0; i < upgrades.size(); i++) {
				Upgrade u = upgrades.get(i);
				int row = i / upgradesPerRow;
				int col = i % upgradesPerRow;
				int bx = x + (col * buttonWidth);
				int by = y + (row * buttonHeight);

				// draw button background and border
				int currentCost = u.getCurrentCost();
				if (InvadersApplication.this.money >= currentCost) {
					g.setColor(Color.WHITE);  // affordable: bright
				} else {
					g.setColor(new Color(100, 100, 100));  // not affordable: grey
				}
				g.drawRect(bx, by, buttonWidth - 2, buttonHeight - 2);

				// draw upgrade info: name, cost, level, and effect description
				g.setFont(new Font("Arial", Font.PLAIN, 10));
				g.drawString(u.name, bx + 5, by + 15);
				g.drawString("$" + currentCost, bx + 5, by + 28);
				g.drawString(u.getStatString(), bx + 5, by + 41);
			}
		}
	}

	public static void main(String[] args) {
		SwingUtilities.invokeLater(InvadersApplication::new);
	}
}

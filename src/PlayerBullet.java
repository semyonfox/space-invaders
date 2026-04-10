import java.awt.*;

/**
 * projectile fired by the player spaceship
 * extends sprite2d to inherit position, velocity, and rendering
 * 
 * differs from aliens/spaceship: bullets only exist briefly and move in a single direction
 * override move() to travel upward (negative y) until leaving screen
 */
public class PlayerBullet extends Sprite2D {
	private static final double BULLET_SPEED = 15;  // pixels per frame; tuned to be faster than alien movement
	public static final int MAX_PIERCE_COUNT = 2;
	
	public int damage = 1;  // current damage this bullet deals (can reduce after piercing)
	public int aliensHit = 0;  // tracks pierce count - max 2 aliens can be hit

	public PlayerBullet(Image i, int windowWidth) {
		super(i, windowWidth);
		// bullets don't need animation; reuse myImage without myImage2
	}

	/**
	 * move bullet upward (toward top of screen)
	 * called every game frame so bullets smoothly travel
	 */
	public void move() {
		y -= BULLET_SPEED;  // negative speed = upward
	}
}

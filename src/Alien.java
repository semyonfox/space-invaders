import java.awt.*;

/**
 * alien sprite that moves horizontally and descends when hitting screen edges
 * extends sprite2d to inherit position, velocity, and rendering capabilities
 * 
 * demonstrates polymorphism - alien overrides move() and adds reversedirection()
 * for alien-specific behavior while inheriting basic sprite properties
 */
public class Alien extends Sprite2D {
	private static final int DESCENT_DISTANCE = 20;  // pixels to descend when reversing direction
	
	public int health = 1;  // health of alien; dies when <= 0 (configurable for bosses)
	public boolean isAlive = true;  // tracks if alien is still in play
	public boolean isBoss = false;  // special flag for boss aliens (stronger, larger health)

	public Alien(Image i, Image i2, int windowWidth) {
		super(i, windowWidth);
		// second image for animation (alternates with myImage every 50 frames)
		myImage2 = i2;
	}

	/**
	 * take damage from a bullet
	 * returns true if alien dies from this hit
	 */
	public boolean takeDamage(int damage) {
		health -= damage;
		if (health <= 0) {
			isAlive = false;
			return true;  // alien is dead
		}
		return false;  // alien survived
	}

	/**
	 * move alien horizontally by its current xspeed
	 * called every game frame so the alien smoothly glides across the screen
	 * 
	 * note: movement assumes constant frame time (20ms). if frames are inconsistent
	 * (stuttering), aliens will appear to speed up/slow down. consider implementing
	 * delta time: x += xSpeed * deltaTime for frame-rate independent movement
	 */
	public void move() {
		x += xSpeed;
	}

	/**
	 * reverse horizontal direction and descend one row
	 * called by game loop when any alien hits a screen edge
	 * 
	 * negating xspeed reverses direction (positive becomes negative and vice versa)
	 * moving down creates the classic space invaders descent effect
	 */
	public void reverseDirection() {
		xSpeed = -xSpeed;
		y += DESCENT_DISTANCE;
	}
}
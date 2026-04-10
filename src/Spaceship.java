import java.awt.*;

/**
 * player-controlled spaceship sprite
 * extends sprite2d to inherit position, velocity, and rendering
 * 
 * difference from alien: spaceship implements boundary clamping in move()
 * so the player can't move off-screen. aliens use edge detection and reversal instead
 */
public class Spaceship extends Sprite2D {

	public Spaceship(Image i, int windowWidth) {
		super(i, windowWidth);
	}

	/**
	 * move spaceship horizontally and keep it within screen bounds
	 * called every frame, applying velocity set by keyboard input
	 * clamps position after moving to ensure ship doesn't go off-screen
	 */
	public void move() {
		x += xSpeed;

		// keep spaceship within screen bounds
		if (x < 0) {
			x = 0;
		} else if (x + imageWidth > winWidth) {
			x = winWidth - imageWidth;
		}
	}
}
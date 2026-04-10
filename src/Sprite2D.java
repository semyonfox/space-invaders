import java.awt.*;

/**
 * base class for all 2d sprites in the game
 * represents a game object with position, velocity, and a visual representation
 * 
 * uses protected members so subclasses (alien, spaceship) can directly access and modify
 * position/velocity without getter/setter overhead - common pattern in game development
 * where performance matters more than strict encapsulation
 */
public class Sprite2D {
	private static final int ANIMATION_CYCLE_FRAMES = 100;
	private static final int ANIMATION_SWITCH_FRAME = 50;

	// protected allows subclasses to access these fields directly
	protected double x, y;
	protected double xSpeed = 0;
	protected Image myImage;
	protected Image myImage2;  // second image for animation (used by aliens)
	protected int framesDrawn = 0;  // counts frames since creation; used for animation timing
	protected int imageWidth;
	protected int imageHeight;
	protected int winWidth;

	/**
	 * initialize sprite with an image and screen dimensions
	 * screen width needed by subclasses for boundary checking
	 */
	public Sprite2D(Image i, int winWidth) {
		myImage = i;
		this.winWidth = winWidth;
		// cache image dimensions instead of querying repeatedly
		// used for collision detection and boundary checking
		imageWidth = i.getWidth(null);
		imageHeight = i.getHeight(null);
	}

	public void setPosition(double xx, double yy) {
		x = xx;
		y = yy;
	}

	// positive values move right, negative move left
	public void setXSpeed(double xSpeed) {
		this.xSpeed = xSpeed;
	}

	// subclasses can override for custom rendering
	public void paint(Graphics g) {
		// if we have two images, alternate between them using frame counter
		// framesDrawn % 100 cycles 0-99 repeatedly; first 50 frames show image1, next 50 show image2
		// this avoids needing a separate timer object—reuses the game loop's frame counter
		if (myImage2 != null && framesDrawn % ANIMATION_CYCLE_FRAMES < ANIMATION_SWITCH_FRAME) {
			g.drawImage(myImage2, (int)x, (int)y, null);
		} else {
			g.drawImage(myImage, (int)x, (int)y, null);
		}
		framesDrawn++;
	}
}

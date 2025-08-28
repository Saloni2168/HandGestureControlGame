import javax.swing.*;
import java.awt.*;
import java.util.Random;
import java.util.List;
import java.util.ArrayList;

import java.awt.event.*;
import java.util.List;

// OpenCV
import nu.pattern.OpenCV;              // from org.openpnp:opencv bundle
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.opencv.utils.*; // optional utility

public class HandControlledDodgeGame {
    public static void main(String[] args) {
        // Load OpenCV native libs bundled by the Maven dependency
        OpenCV.loadLocally();
        SwingUtilities.invokeLater(GameFrame::new);
    }
}

class GameFrame extends JFrame {
    public GameFrame() {
        setTitle("Hand Controlled Dodge Game – Java + OpenCV");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setResizable(false);
        GamePanel panel = new GamePanel();
        setContentPane(panel);
        pack();
        setLocationRelativeTo(null);
        setVisible(true);
        panel.start();
    }
}

class GamePanel extends JPanel implements ActionListener, KeyListener {
    // ---- Game constants ----
    private static final int WIDTH = 800;
    private static final int HEIGHT = 600;
    private static final int GROUND_Y = HEIGHT - 50;

    private static final int PLAYER_W = 60;
    private static final int PLAYER_H = 20;
    private static final int PLAYER_SPEED = 8;

    private static final int OB_W = 30;
    private static final int OB_H = 30;
    private static final int OB_SPEED_MIN = 3;
    private static final int OB_SPEED_MAX = 8;

    private static final int SPAWN_EVERY_MS = 700; // new obstacle every 0.7s

    // ---- State ----
    private Rectangle player = new Rectangle((WIDTH - PLAYER_W) / 2, GROUND_Y - PLAYER_H, PLAYER_W, PLAYER_H);
    private final List<Obstacle> obstacles = new ArrayList<>();
    private final Random rng = new Random();

    private int keyboardDir = 0; // -1 left, 0 none, 1 right
    private volatile int gestureDir = 0;  // updated by camera thread

    private boolean running = false;
    private boolean gameOver = false;

    private long lastSpawn = 0;
    private long score = 0; // increases over time

    private Timer loop; // Swing timer ~60 FPS

    // Gesture thread
    private Thread gestureThread;

    public GamePanel() {
        setPreferredSize(new Dimension(WIDTH, HEIGHT));
        setBackground(Color.BLACK);
        setFocusable(true);
        addKeyListener(this);
        loop = new Timer(16, this); // ~60fps
    }

    public void start() {
        if (running) return;
        running = true;
        gameOver = false;
        obstacles.clear();
        score = 0;
        lastSpawn = System.currentTimeMillis();
        loop.start();
        startGestureThread();
    }

    private void startGestureThread() {
        gestureThread = new Thread(new GestureTracker(dir -> gestureDir = dir));
        gestureThread.setDaemon(true);
        gestureThread.start();
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        if (!running) return;

        // spawn obstacles
        long now = System.currentTimeMillis();
        if (now - lastSpawn >= SPAWN_EVERY_MS) {
            lastSpawn = now;
            int x = rng.nextInt(WIDTH - OB_W);
            int speed = OB_SPEED_MIN + rng.nextInt(OB_SPEED_MAX - OB_SPEED_MIN + 1);
            obstacles.add(new Obstacle(x, -OB_H, speed));
        }

        // movement (keyboard takes priority, else gesture)
        int dir = keyboardDir != 0 ? keyboardDir : gestureDir;
        player.x += dir * PLAYER_SPEED;
        if (player.x < 0) player.x = 0;
        if (player.x > WIDTH - PLAYER_W) player.x = WIDTH - PLAYER_W;

        // update obstacles
        for (Obstacle ob : obstacles) ob.update();
        // remove offscreen & add score
        obstacles.removeIf(ob -> {
            if (ob.y > HEIGHT) { score += 10; return true; }
            return false;
        });

        // collision
        for (Obstacle ob : obstacles) {
            if (player.intersects(ob.getRect())) {
                gameOver = true;
                running = false;
                loop.stop();
                break;
            }
        }

        // passive score over time
        score++;

        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // ground
        g2.setColor(new Color(30, 30, 30));
        g2.fillRect(0, GROUND_Y, WIDTH, HEIGHT - GROUND_Y);

        // player
        g2.setColor(new Color(100, 200, 255));
        g2.fillRect(player.x, player.y, player.width, player.height);

        // obstacles
        g2.setColor(new Color(255, 80, 80));
        for (Obstacle ob : obstacles) {
            Rectangle r = ob.getRect();
            g2.fillOval(r.x, r.y, r.width, r.height);
        }

        // HUD
        g2.setColor(Color.WHITE);
        g2.setFont(g2.getFont().deriveFont(Font.BOLD, 18f));
        String mode = keyboardDir != 0 ? "Keyboard" : (gestureDir == 0 ? "Idle" : (gestureDir < 0 ? "Gesture: LEFT" : "Gesture: RIGHT"));
        g2.drawString("Score: " + score + "   Control: " + mode, 16, 28);
        g2.drawString("Controls: ←/→ or A/D  |  Gesture: move your hand left/right", 16, 52);

        if (!running && gameOver) {
            drawCentered(g2, "GAME OVER – Press R to Restart", HEIGHT/2 - 10);
        } else if (!running) {
            drawCentered(g2, "Paused", HEIGHT/2 - 10);
        }
    }

    private void drawCentered(Graphics2D g2, String msg, int y) {
        FontMetrics fm = g2.getFontMetrics();
        int w = fm.stringWidth(msg);
        g2.drawString(msg, (WIDTH - w) / 2, y);
    }

    // Key handling
    @Override public void keyTyped(KeyEvent e) { }
    @Override public void keyPressed(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.VK_LEFT || e.getKeyCode() == KeyEvent.VK_A) keyboardDir = -1;
        if (e.getKeyCode() == KeyEvent.VK_RIGHT || e.getKeyCode() == KeyEvent.VK_D) keyboardDir = 1;
        if (e.getKeyCode() == KeyEvent.VK_R && !running) { // restart
            player.x = (WIDTH - PLAYER_W) / 2;
            obstacles.clear();
            gameOver = false;
            running = true;
            loop.start();
        }
    }
    @Override public void keyReleased(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.VK_LEFT || e.getKeyCode() == KeyEvent.VK_A) if (keyboardDir == -1) keyboardDir = 0;
        if (e.getKeyCode() == KeyEvent.VK_RIGHT || e.getKeyCode() == KeyEvent.VK_D) if (keyboardDir == 1) keyboardDir = 0;
    }
}

class Obstacle {
    int x, y, speed;
    static final int W = 30, H = 30;
    Obstacle(int x, int y, int speed) { this.x = x; this.y = y; this.speed = speed; }
    void update() { y += speed; }
    Rectangle getRect() { return new Rectangle(x, y, W, H); }
}

// ---- Gesture Tracking with OpenCV ----
class GestureTracker implements Runnable {
    private final java.util.function.IntConsumer setDir;

    public GestureTracker(java.util.function.IntConsumer setDir) { this.setDir = setDir; }

    @Override
    public void run() {
        VideoCapture cam = new VideoCapture(0); // default camera
        if (!cam.isOpened()) {
            System.err.println("Camera not found. Gesture control disabled.");
            return;
        }

        Mat frame = new Mat();
        Mat gray = new Mat();
        Mat prevGray = new Mat();
        Mat diff = new Mat();
        Mat thresh = new Mat();

        try {
            while (true) {
                if (!cam.read(frame) || frame.empty()) { setDir.accept(0); continue; }

                // smaller frame for speed
                Imgproc.resize(frame, frame, new Size(320, 240));

                // grayscale + blur
                Imgproc.cvtColor(frame, gray, Imgproc.COLOR_BGR2GRAY);
                Imgproc.GaussianBlur(gray, gray, new Size(9, 9), 0);

                if (prevGray.empty()) {
                    gray.copyTo(prevGray);
                    setDir.accept(0);
                    continue;
                }

                Core.absdiff(gray, prevGray, diff);
                Imgproc.threshold(diff, thresh, 25, 255, Imgproc.THRESH_BINARY);
                Imgproc.dilate(thresh, thresh, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(5,5)));

                // find contours
                java.util.List<MatOfPoint> contours = new java.util.ArrayList<>();
                Imgproc.findContours(thresh, contours, new Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);

                // choose the largest motion area
                double maxArea = 0;
                Rect maxRect = null;
                for (MatOfPoint c : contours) {
                    Rect r = Imgproc.boundingRect(c);
                    double area = r.area();
                    if (area > maxArea) {
                        maxArea = area;
                        maxRect = r;
                    }
                }

                int dir = 0; // -1 left, 0 none, 1 right
                if (maxRect != null && maxArea > 800) { // ignore tiny noise
                    int cx = maxRect.x + maxRect.width / 2;
                    int width = gray.width();
                    int left = width / 3;
                    int right = (width * 2) / 3;
                    if (cx < left) dir = -1; else if (cx > right) dir = 1; else dir = 0;
                }
                setDir.accept(dir);

                // update previous
                gray.copyTo(prevGray);

                // small sleep to reduce CPU
                try { Thread.sleep(10); } catch (InterruptedException ie) { break; }
            }
        } finally {
            cam.release();
            frame.release(); gray.release(); prevGray.release(); diff.release(); thresh.release();
            setDir.accept(0);
        }
    }
}
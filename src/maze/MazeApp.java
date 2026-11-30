/**
 * ES234317-Algorithm and Data Structures
 * Semester Ganjil, 2026/2027
 * Group Capstone Project
 * Group #1
 * 1 - 5026251059 - Zafira Najla Rinjani (zfraaa7)
 * 2 - 5026251131 - Najmi Ufaira Azzani (najmiufaira)
 */
package maze;

import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

public final class MazeApp extends JPanel {
    static final Maze DEMO = new Maze("S..#...", ".#.#.#.", "...#.#.", ".#...#E", ".......");
    private final GameState game;
    private final JLabel[][] tiles;
    private final JLabel message = new JLabel();
    private Cell hint;

    public MazeApp(GameState game) {
        super(new BorderLayout(8, 8));
        this.game = game;
        setBorder(new EmptyBorder(12, 12, 12, 12));
        Maze maze = game.maze();
        tiles = new JLabel[maze.height()][maze.width()];
        JPanel grid = new JPanel(new GridLayout(maze.height(), maze.width(), 2, 2));
        for (int r = 0; r < maze.height(); r++) {
            for (int c = 0; c < maze.width(); c++) {
                JLabel tile = new JLabel("", SwingConstants.CENTER);
                tile.setPreferredSize(new Dimension(42, 42));
                tile.setOpaque(true);
                tiles[r][c] = tile;
                grid.add(tile);
            }
        }
        JPanel bar = new JPanel();
        direction(bar, "Up", "UP", -1, 0);
        direction(bar, "Down", "DOWN", 1, 0);
        direction(bar, "Left", "LEFT", 0, -1);
        direction(bar, "Right", "RIGHT", 0, 1);
        JButton ask = new JButton("Hint");
        ask.addActionListener(e -> showHint());
        bar.add(ask);
        JButton reset = new JButton("Restart");
        reset.addActionListener(e -> { game.reset(); hint = null; draw("Restarted."); });
        bar.add(reset);
        add(grid, BorderLayout.CENTER);
        add(bar, BorderLayout.NORTH);
        add(message, BorderLayout.SOUTH);
        draw("Guide P to E. Use the arrow keys or buttons.");
    }

    private void direction(JPanel bar, String label, String key, int dr, int dc) {
        Action action = new AbstractAction(label) {
            public void actionPerformed(ActionEvent event) {
                if (game.won()) { draw("Exit reached. Restart to play again."); return; }
                boolean moved = game.move(dr, dc);
                if (moved) hint = null;
                draw(game.won() ? "Exit reached!" : moved ? "Keep exploring." : "No move.");
            }
        };
        bar.add(new JButton(action));
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, action);
    }

    private void showHint() {
        if (game.won()) { draw("Already at the exit."); return; }
        try {
            List<Cell> route = game.route();
            hint = route.size() > 1 ? route.get(1) : null;
            draw(hint == null ? "No route to the exit." : "Try the tile marked +.");
        } catch (UnsupportedOperationException unfinished) {
            draw(unfinished.getMessage());
        }
    }

    private void draw(String feedback) {
        Maze maze = game.maze();
        for (int r = 0; r < tiles.length; r++) {
            for (int c = 0; c < tiles[r].length; c++) {
                Cell p = new Cell(r, c);
                JLabel tile = tiles[r][c];
                String mark = p.equals(game.player()) ? "P" : p.equals(hint) ? "+" :
                        p.equals(maze.exit()) ? "E" : p.equals(maze.start()) ? "S" :
                        maze.open(p) ? "" : "#";
                tile.setText(mark);
                tile.setBackground(maze.open(p) ? new Color(225, 240, 234) : Color.DARK_GRAY);
                tile.setForeground(maze.open(p) ? Color.BLACK : Color.WHITE);
            }
        }
        message.setText("Moves " + game.moves() + "   |   " + feedback);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Maze Escape | ES234317");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.add(new MazeApp(new GameState(DEMO, new BfsFinder())));
            frame.pack();
            frame.setLocationByPlatform(true);
            frame.setVisible(true);
        });
    }
}

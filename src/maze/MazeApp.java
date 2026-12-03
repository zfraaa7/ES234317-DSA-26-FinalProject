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
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.sound.sampled.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

public final class MazeApp extends JPanel {
    static final Maze DEMO = new Maze("S..#...", ".#.#.#.", "...#.#.", ".#...#E", ".......");
    private static final PathFinder FINDER = new BfsFinder();

    // =====================================================================
    //  INPUT SOUND EFFECT DI SINI
    //  Isi dengan path file lokal ATAU link langsung ke file .wav
    //  Contoh lokal : "sounds/move.wav"   (relatif terhadap folder project)
    //                 "C:/Users/kamu/Music/move.wav"
    //  Contoh link  : "https://situs-kamu.com/move.wav" (harus link langsung ke file .wav)
    //  Kosongkan ("") untuk memakai bunyi bawaan (dibuat lewat kode).
    //  Format harus WAV. MP3 dan link YouTube tidak bisa dipakai langsung.
    // =====================================================================
    static final String SFX_MOVE    = "";   // saat berhasil melangkah
    static final String SFX_BUMP    = "";   // saat nabrak tembok
    static final String SFX_HINT    = "";   // saat tombol Hint ditekan
    static final String SFX_WIN     = "";   // saat sampai di pintu exit
    static final String SFX_RESTART = "";   // saat Restart
    static final String SFX_NEXT    = "";   // saat maze baru muncul
    static final String SFX_DEAD    = "";   // saat ketangkap monster
    // =====================================================================

    // ---- Pengaturan monster (waktu dalam milidetik) ----
    private static final int MONSTER_DELAY = 2500;   // jeda sebelum muncul, dihitung dari langkah pertama
    private static final int MONSTER_STEP = 650;     // jeda tiap langkah di level 1 (makin kecil makin cepat)
    private static final int MONSTER_FASTER = 50;    // pengurangan jeda tiap naik level
    private static final int MONSTER_FASTEST = 350;  // batas paling cepat

    private static final int T = 56; // ukuran logis satu tile (papan di-skala otomatis)

    private GameState game;
    private int level = 1;
    private final Board board;
    private final JLabel message = new JLabel();
    private final SoundFx sfx = new SoundFx();
    private javax.swing.Timer advance;   // jeda sebelum pindah level otomatis
    private Cell hint;
    private Cell monster;                  // null = monster belum muncul
    private boolean dead;
    private javax.swing.Timer hunter;      // menggerakkan monster
    private javax.swing.Timer revive;      // jeda setelah mati sebelum ulang

    public MazeApp(GameState initial) {
        super(new BorderLayout(8, 8));
        this.game = initial;
        this.board = new Board(); // dibuat setelah game terisi
        resetMonster();
        setBackground(new Color(28, 32, 48));
        setBorder(new EmptyBorder(12, 12, 12, 12));

        sfx.load("move", SFX_MOVE, SoundFx.tone(660, 70));
        sfx.load("bump", SFX_BUMP, SoundFx.thud(220));
        sfx.load("hint", SFX_HINT, SoundFx.tone(880, 160));
        sfx.load("win", SFX_WIN, SoundFx.tone(1040, 450));
        sfx.load("restart", SFX_RESTART, SoundFx.tone(440, 150));
        sfx.load("next", SFX_NEXT, SoundFx.tone(740, 220));
        sfx.load("dead", SFX_DEAD, SoundFx.thud(700));

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 0));
        bar.setOpaque(false);
        direction(bar, "\u2191", "UP", -1, 0);
        direction(bar, "\u2193", "DOWN", 1, 0);
        direction(bar, "\u2190", "LEFT", 0, -1);
        direction(bar, "\u2192", "RIGHT", 0, 1);
        JButton ask = styled(new JButton("Hint"));
        ask.addActionListener(e -> showHint());
        bar.add(ask);
        JButton reset = styled(new JButton("Restart"));
        reset.addActionListener(e -> {
            stopAdvance();
            resetMonster();
            this.game.reset();
            hint = null;
            board.snap();
            sfx.play("restart");
            draw("Restarted.");
        });
        bar.add(reset);
        JButton fresh = styled(new JButton("New Maze"));
        fresh.addActionListener(e -> loadLevel(level));
        bar.add(fresh);

        message.setForeground(new Color(235, 235, 245));
        message.setHorizontalAlignment(SwingConstants.CENTER);
        message.setFont(message.getFont().deriveFont(Font.BOLD, 14f));

        add(board, BorderLayout.CENTER);
        add(bar, BorderLayout.NORTH);
        add(message, BorderLayout.SOUTH);
        draw("Guide the cat to the door. Use the arrow keys or buttons.");
    }

    private JButton styled(JButton b) {
        b.setFocusable(false); // supaya tombol panah keyboard tidak "tertahan" di tombol
        b.setBackground(new Color(70, 80, 120));
        b.setForeground(Color.WHITE);
        b.setBorder(new EmptyBorder(8, 14, 8, 14));
        return b;
    }

    private void direction(JPanel bar, String label, String key, int dr, int dc) {
        Action action = new AbstractAction(label) {
            public void actionPerformed(ActionEvent event) {
                if (dead) return;
                if (game.won()) { draw("Exit reached! Next level is coming..."); return; }
                boolean moved = game.move(dr, dc);
                if (moved) {
                    hint = null;
                    board.face(dc);
                    if (game.won()) {
                        hunter.stop();
                        sfx.play("win");
                        scheduleNext();
                    } else {
                        sfx.play("move");
                        if (game.player().equals(monster)) { die(); return; }
                        if (!hunter.isRunning()) hunter.start();
                    }
                } else {
                    board.bump(dr, dc);
                    sfx.play("bump");
                }
                draw(game.won() ? "Exit reached! Next level is coming..."
                        : moved ? "Keep exploring." : "Bonk! Ada tembok.");
            }
        };
        bar.add(styled(new JButton(action)));
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, action);
    }

    private void showHint() {
        if (dead) return;
        if (game.won()) { draw("Already at the exit."); return; }
        try {
            List<Cell> route = game.route();
            hint = route.size() > 1 ? route.get(1) : null;
            sfx.play("hint");
            draw(hint == null ? "No route to the exit." : "Try the glowing tile marked +.");
        } catch (UnsupportedOperationException unfinished) {
            draw(unfinished.getMessage());
        }
    }

    // ------------------------------------------------------------------
    //  Monster: muncul dari petak start, lalu mengejar lewat jalur terpendek
    // ------------------------------------------------------------------
    private void moveMonster() {
        if (dead || game.won()) { hunter.stop(); return; }
        if (monster == null) {
            // tunggu sampai kucing cukup jauh dari start, supaya tidak langsung mati
            Cell s = game.maze().start(), c = game.player();
            if (Math.abs(c.row() - s.row()) + Math.abs(c.col() - s.col()) < 2) return;
            monster = s;
            board.snapMonster();
            hunter.setDelay(Math.max(MONSTER_FASTEST, MONSTER_STEP - MONSTER_FASTER * (level - 1)));
            draw("Awas, monsternya muncul! Lari!");
        } else {
            monster = chase(game.maze(), monster, game.player());
        }
        if (monster.equals(game.player())) die();
        else board.repaint();
    }

    /** BFS dari target ke arah monster; hasilnya satu langkah terdekat menuju target. */
    static Cell chase(Maze maze, Cell from, Cell target) {
        if (from.equals(target)) return from;
        int[][] dirs = {{-1, 0}, {0, 1}, {1, 0}, {0, -1}};
        boolean[][] seen = new boolean[maze.height()][maze.width()];
        Deque<Cell> queue = new ArrayDeque<>();
        queue.add(target);
        seen[target.row()][target.col()] = true;
        while (!queue.isEmpty()) {
            Cell cur = queue.poll();
            for (int[] d : dirs) {
                Cell n = cur.offset(d[0], d[1]);
                if (n.row() < 0 || n.row() >= maze.height() || n.col() < 0 || n.col() >= maze.width()
                        || seen[n.row()][n.col()] || !maze.open(n)) continue;
                if (n.equals(from)) return cur;
                seen[n.row()][n.col()] = true;
                queue.add(n);
            }
        }
        return from;
    }

    /** Ketangkap: tampilkan sebentar, lalu ulang dari level 1. */
    private void die() {
        dead = true;
        hint = null;
        hunter.stop();
        sfx.play("dead");
        draw("MATI! Kamu ketangkap monster. Ulang dari awal...");
        revive = new javax.swing.Timer(1800, e -> restartFromBeginning());
        revive.setRepeats(false);
        revive.start();
    }

    private void restartFromBeginning() {
        resetMonster();
        level = 1;
        game = new GameState(DEMO, FINDER);
        board.reload();
        sfx.play("restart");
        draw("Mulai lagi dari level 1. Hati-hati!");
    }

    private void resetMonster() {
        if (hunter != null) hunter.stop();
        if (revive != null) revive.stop();
        hunter = new javax.swing.Timer(MONSTER_DELAY, e -> moveMonster());
        monster = null;
        dead = false;
    }

    // ------------------------------------------------------------------
    //  Level & maze acak
    // ------------------------------------------------------------------
    private void scheduleNext() {
        stopAdvance();
        advance = new javax.swing.Timer(1700, e -> loadLevel(level + 1));
        advance.setRepeats(false);
        advance.start();
    }

    private void stopAdvance() {
        if (advance != null) advance.stop();
    }

    /** Buat maze acak untuk level n (makin tinggi makin besar), lalu ganti game. */
    private void loadLevel(int n) {
        stopAdvance();
        resetMonster();
        level = n;
        game = new GameState(generate(n), FINDER);
        hint = null;
        board.reload();
        sfx.play("next");
        draw("New maze! Posisi tembok dan exit berubah.");
    }

    /**
     * Maze acak dengan DFS + stack (recursive backtracker) pada grid ganjil.
     * Sebagian tembok dibuka acak supaya ada beberapa jalur. Exit dipilih acak
     * di antara petak terjauh dari start (jarak dihitung dengan BFS).
     */
    static Maze generate(int level) {
        int w = Math.min(7 + 2 * (level - 1), 15);
        int h = Math.min(5 + 2 * (level - 1), 11);
        Random rnd = new Random();
        char[][] g = new char[h][w];
        for (char[] row : g) Arrays.fill(row, '#');

        int[][] jump = {{-2, 0}, {0, 2}, {2, 0}, {0, -2}};
        Deque<int[]> stack = new ArrayDeque<>();
        g[0][0] = '.';
        stack.push(new int[]{0, 0});
        while (!stack.isEmpty()) {
            int[] cur = stack.peek();
            List<int[]> options = new ArrayList<>();
            for (int[] d : jump) {
                int nr = cur[0] + d[0], nc = cur[1] + d[1];
                if (nr >= 0 && nr < h && nc >= 0 && nc < w && g[nr][nc] == '#') options.add(d);
            }
            if (options.isEmpty()) { stack.pop(); continue; }
            int[] d = options.get(rnd.nextInt(options.size()));
            g[cur[0] + d[0] / 2][cur[1] + d[1] / 2] = '.';
            g[cur[0] + d[0]][cur[1] + d[1]] = '.';
            stack.push(new int[]{cur[0] + d[0], cur[1] + d[1]});
        }

        // buka beberapa tembok di antara dua lorong supaya tidak cuma satu jalur
        for (int r = 0; r < h; r++) {
            for (int c = 0; c < w; c++) {
                boolean between = (r % 2 == 0 && c % 2 == 1) || (r % 2 == 1 && c % 2 == 0);
                if (between && g[r][c] == '#' && rnd.nextDouble() < 0.12) g[r][c] = '.';
            }
        }

        // BFS dari start untuk mencari petak terjauh
        int[][] dist = new int[h][w];
        for (int[] row : dist) Arrays.fill(row, -1);
        int[][] dirs = {{-1, 0}, {0, 1}, {1, 0}, {0, -1}};
        Deque<int[]> queue = new ArrayDeque<>();
        dist[0][0] = 0;
        queue.add(new int[]{0, 0});
        int max = 0;
        while (!queue.isEmpty()) {
            int[] cur = queue.poll();
            max = Math.max(max, dist[cur[0]][cur[1]]);
            for (int[] d : dirs) {
                int nr = cur[0] + d[0], nc = cur[1] + d[1];
                if (nr >= 0 && nr < h && nc >= 0 && nc < w && g[nr][nc] != '#' && dist[nr][nc] < 0) {
                    dist[nr][nc] = dist[cur[0]][cur[1]] + 1;
                    queue.add(new int[]{nr, nc});
                }
            }
        }
        List<int[]> far = new ArrayList<>();
        for (int r = 0; r < h; r++) {
            for (int c = 0; c < w; c++) {
                if (dist[r][c] > 0 && dist[r][c] >= max * 0.7) far.add(new int[]{r, c});
            }
        }
        int[] exit = far.get(rnd.nextInt(far.size()));
        g[0][0] = 'S';
        g[exit[0]][exit[1]] = 'E';

        String[] rows = new String[h];
        for (int r = 0; r < h; r++) rows[r] = new String(g[r]);
        return new Maze(rows);
    }

    private void draw(String feedback) {
        message.setText("Level " + level + "   |   Moves " + game.moves() + "   |   " + feedback);
        board.repaint();
    }

    // ------------------------------------------------------------------
    //  Papan permainan: digambar manual, di-skala mengikuti ukuran jendela
    // ------------------------------------------------------------------
    private final class Board extends JPanel {
        private double px, py;                 // posisi kucing (koordinat logis)
        private double mx, my;                 // posisi monster (koordinat logis)
        private int faceX = 1;                 // arah hadap: -1 kiri, 1 kanan
        private long bumpAt = -1;              // waktu terakhir nabrak
        private int bumpDr, bumpDc;            // arah tabrakan
        private Cell bumpCell;                 // petak yang ditabrak
        private final long start = System.currentTimeMillis();

        Board() {
            setMinimumSize(new Dimension(160, 160));
            setOpaque(false);
            reload();
            new javax.swing.Timer(25, e -> {
                double tx = game.player().col() * T, ty = game.player().row() * T;
                px += (tx - px) * 0.35;
                py += (ty - py) * 0.35;
                if (Math.abs(tx - px) < 0.5) px = tx;
                if (Math.abs(ty - py) < 0.5) py = ty;
                if (monster != null) {
                    mx += (monster.col() * T - mx) * 0.25;
                    my += (monster.row() * T - my) * 0.25;
                }
                repaint();
            }).start();
        }

        /** Dipanggil saat game diganti (maze baru). */
        void reload() {
            Maze m = game.maze();
            setPreferredSize(new Dimension(m.width() * 72, m.height() * 72));
            bumpAt = -1;
            bumpCell = null;
            faceX = 1;
            snap();
            revalidate();
            repaint();
        }

        void snap() {
            px = game.player().col() * T;
            py = game.player().row() * T;
        }

        void snapMonster() {
            mx = monster.col() * T;
            my = monster.row() * T;
        }

        void face(int dc) { if (dc != 0) faceX = dc; }

        void bump(int dr, int dc) {
            bumpAt = System.currentTimeMillis();
            bumpDr = dr;
            bumpDc = dc;
            bumpCell = game.player().offset(dr, dc);
            if (dc != 0) faceX = dc;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Maze maze = game.maze();
            double time = (System.currentTimeMillis() - start) / 1000.0;

            // skala otomatis: papan memenuhi jendela dan selalu di tengah
            double scale = Math.min((double) getWidth() / (maze.width() * T),
                                    (double) getHeight() / (maze.height() * T));
            double offX = (getWidth() - maze.width() * T * scale) / 2;
            double offY = (getHeight() - maze.height() * T * scale) / 2;
            g.translate(offX, offY);
            g.scale(scale, scale);

            double bumpT = bumpAt < 0 ? 1 : (System.currentTimeMillis() - bumpAt) / 260.0;

            for (int r = 0; r < maze.height(); r++) {
                for (int c = 0; c < maze.width(); c++) {
                    Cell p = new Cell(r, c);
                    int x = c * T, y = r * T;
                    if (!maze.open(p)) {
                        wall(g, x, y, r, c);
                        if (bumpT < 1 && p.equals(bumpCell)) {   // tembok berkedip merah
                            g.setColor(new Color(255, 70, 70, (int) (150 * (1 - bumpT))));
                            g.fillRect(x, y, T, T);
                        }
                        continue;
                    }
                    floor(g, x, y, r, c);
                    if (p.equals(maze.start())) startPad(g, x, y);
                    if (p.equals(maze.exit())) door(g, x, y, game.won(), time);
                    if (p.equals(hint)) hintMark(g, x, y, time);
                }
            }
            cat(g, px, py, time, bumpT);
            if (monster != null) monster(g, mx, my, time);
            if (dead) {                                          // layar memerah saat mati
                g.setColor(new Color(180, 0, 0, 110));
                g.fillRect(0, 0, maze.width() * T, maze.height() * T);
            }
            g.dispose();
        }

        private void floor(Graphics2D g, int x, int y, int r, int c) {
            g.setColor((r + c) % 2 == 0 ? new Color(214, 236, 222) : new Color(198, 224, 208));
            g.fillRect(x, y, T, T);
        }

        /** Tembok bata: warna, susunan bata, lumut, dan retakan berbeda tiap blok. */
        private void wall(Graphics2D g, int x, int y, int r, int c) {
            int h = Math.floorMod(r * 31 + c * 17 + r * c * 7, 4);
            Color[] tones = {
                new Color(120, 82, 78), new Color(132, 90, 84),
                new Color(108, 76, 80), new Color(126, 98, 88)
            };
            g.setColor(tones[h]);
            g.fillRect(x, y, T, T);
            g.setColor(new Color(70, 48, 50));
            g.setStroke(new BasicStroke(1f));
            int rowH = T / 4;
            for (int i = 0; i < 4; i++) {
                int yy = y + i * rowH;
                g.drawLine(x, yy, x + T, yy);
                int shift = ((i + h) % 2 == 0) ? 0 : T / 4;
                for (int bx = x + shift; bx < x + T; bx += T / 2) {
                    g.drawLine(bx, yy, bx, yy + rowH);
                }
            }
            int v = Math.floorMod(r * 13 + c * 29 + r * c * 5, 11);
            if (v < 3) {                                       // lumut
                g.setColor(new Color(90, 140, 80, 150));
                g.fillOval(x + 4 + v * 5, y + T - 18, 20, 12);
                g.fillOval(x + 20 + v * 3, y + T - 14, 16, 10);
            } else if (v == 3 || v == 4) {                      // retakan
                g.setColor(new Color(45, 30, 32));
                g.setStroke(new BasicStroke(1.6f));
                g.drawLine(x + 14, y + 6, x + 24, y + 22);
                g.drawLine(x + 24, y + 22, x + 18, y + 32);
                g.drawLine(x + 24, y + 22, x + 36, y + 28);
            }
            g.setColor(new Color(255, 255, 255, 40));
            g.fillRect(x, y, T, 3);
            g.setColor(new Color(0, 0, 0, 55));
            g.fillRect(x, y + T - 4, T, 4);
        }

        private void startPad(Graphics2D g, int x, int y) {
            g.setColor(new Color(90, 140, 220, 120));
            g.fillOval(x + 8, y + 12, T - 16, T - 24);
            g.setColor(new Color(60, 100, 190));
            g.setStroke(new BasicStroke(2f));
            g.drawOval(x + 8, y + 12, T - 16, T - 24);
        }

        /** Pintu exit: tertutup, lalu terbuka bercahaya saat menang. */
        private void door(Graphics2D g, int x, int y, boolean open, double time) {
            if (open) {
                int a = (int) (90 + 60 * Math.sin(time * 6));
                g.setColor(new Color(255, 230, 120, Math.max(40, a)));
                g.fillOval(x - 2, y - 2, T + 4, T + 4);
            }
            g.setColor(new Color(70, 45, 25));
            g.fill(new RoundRectangle2D.Double(x + 9, y + 3, T - 18, T - 4, 18, 18));
            if (open) {
                g.setColor(new Color(255, 240, 170));
                g.fillRoundRect(x + 13, y + 8, T - 26, T - 10, 12, 12);
                g.setColor(new Color(150, 95, 45));
                g.fillPolygon(new int[]{x + 13, x + 22, x + 22, x + 13},
                              new int[]{y + 8, y + 12, y + T - 8, y + T - 3}, 4);
            } else {
                g.setColor(new Color(160, 100, 50));
                g.fillRoundRect(x + 13, y + 8, T - 26, T - 10, 12, 12);
                g.setColor(new Color(120, 72, 34));
                g.setStroke(new BasicStroke(1f));
                g.drawLine(x + T / 2, y + 10, x + T / 2, y + T - 4);
                g.setColor(new Color(250, 200, 60));
                g.fillOval(x + T - 22, y + T / 2, 6, 6);
            }
        }

        private void hintMark(Graphics2D g, int x, int y, double time) {
            int a = (int) (110 + 90 * Math.sin(time * 5));
            g.setColor(new Color(255, 215, 60, Math.max(60, Math.min(220, a))));
            g.fillRoundRect(x + 6, y + 6, T - 12, T - 12, 14, 14);
            g.setColor(new Color(150, 100, 0));
            g.setFont(g.getFont().deriveFont(Font.BOLD, 22f));
            FontMetrics fm = g.getFontMetrics();
            g.drawString("+", x + (T - fm.stringWidth("+")) / 2, y + (T + fm.getAscent()) / 2 - 3);
        }

        /** Monster ungu bertanduk yang melayang. */
        private void monster(Graphics2D g, double x, double y, double time) {
            int cx = (int) (x + T / 2), cy = (int) (y + T / 2 + Math.sin(time * 8) * 3);
            g.setColor(new Color(0, 0, 0, 60));
            g.fillOval(cx - 15, (int) y + T - 12, 30, 8);
            g.setColor(new Color(235, 225, 200));                // tanduk
            g.fillPolygon(new int[]{cx - 15, cx - 6, cx - 19}, new int[]{cy - 10, cy - 17, cy - 26}, 3);
            g.fillPolygon(new int[]{cx + 15, cx + 6, cx + 19}, new int[]{cy - 10, cy - 17, cy - 26}, 3);
            g.setColor(new Color(110, 50, 150));                 // badan
            g.fillOval(cx - 19, cy - 19, 38, 36);
            for (int i = 0; i < 4; i++) g.fillOval(cx - 19 + i * 10, cy + 8, 9, 13);
            g.setColor(new Color(255, 230, 60));                 // mata
            g.fillOval(cx - 12, cy - 10, 10, 9);
            g.fillOval(cx + 2, cy - 10, 10, 9);
            g.setColor(new Color(180, 0, 0));
            g.fillOval(cx - 8, cy - 8, 4, 5);
            g.fillOval(cx + 4, cy - 8, 4, 5);
            g.setColor(new Color(40, 10, 40));                   // mulut + taring
            g.fillRoundRect(cx - 10, cy + 3, 20, 8, 8, 8);
            g.setColor(Color.WHITE);
            g.fillPolygon(new int[]{cx - 7, cx - 3, cx - 5}, new int[]{cy + 3, cy + 3, cy + 8}, 3);
            g.fillPolygon(new int[]{cx + 3, cx + 7, cx + 5}, new int[]{cy + 3, cy + 3, cy + 8}, 3);
        }

        /** Karakter kucing: melompat kecil saat berjalan, terpental saat nabrak. */
        private void cat(Graphics2D g, double x, double y, double time, double bumpT) {
            double bob = Math.sin(time * 7) * 2;
            double moving = Math.abs(game.player().col() * T - px) + Math.abs(game.player().row() * T - py);
            if (moving > 1) bob = -Math.abs(Math.sin(time * 18)) * 5;

            double recoilX = 0, recoilY = 0;
            if (bumpT < 1) {
                double o = Math.sin(Math.PI * bumpT) * 10;
                recoilX = bumpDc * o;
                recoilY = bumpDr * o;
            }
            int cx = (int) (x + T / 2 + recoilX), cy = (int) (y + T / 2 + bob + recoilY);
            Color fur = new Color(240, 150, 60), dark = new Color(200, 110, 30);

            g.setColor(new Color(0, 0, 0, 50));
            g.fillOval(cx - 14, (int) y + T - 14, 28, 8);

            g.setColor(dark);
            g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawArc(cx - faceX * 24, cy - 2, 20, 22, faceX > 0 ? 90 : -90, 180);

            g.setColor(fur);
            g.fillOval(cx - 14, cy - 4, 28, 22);
            g.fillOval(cx - 13, cy - 19, 26, 24);
            g.fillPolygon(new int[]{cx - 13, cx - 5, cx - 12},
                          new int[]{cy - 11, cy - 17, cy - 25}, 3);
            g.fillPolygon(new int[]{cx + 13, cx + 5, cx + 12},
                          new int[]{cy - 11, cy - 17, cy - 25}, 3);
            g.setColor(dark);
            g.fillOval(cx - 5, cy - 18, 10, 6);

            g.setColor(Color.WHITE);
            g.fillOval(cx - 9, cy - 12, 8, 8);
            g.fillOval(cx + 1, cy - 12, 8, 8);
            g.setColor(Color.BLACK);
            g.fillOval(cx - 7 + faceX, cy - 10, 4, 4);
            g.fillOval(cx + 3 + faceX, cy - 10, 4, 4);
            g.setColor(new Color(230, 90, 110));
            g.fillOval(cx - 2, cy - 4, 4, 3);
        }
    }

    // ------------------------------------------------------------------
    //  Sound effect: data suara disimpan di memori, tiap bunyi diputar
    //  lewat SourceDataLine di thread sendiri (lebih andal daripada Clip).
    // ------------------------------------------------------------------
    private static final class SoundFx {
        static final AudioFormat PCM = new AudioFormat(22050f, 16, 1, true, false);
        private final Map<String, byte[]> data = new HashMap<>();
        private final Map<String, AudioFormat> formats = new HashMap<>();
        private volatile boolean warned;

        SoundFx() {
            if (AudioSystem.getMixerInfo().length == 0) {
                System.err.println("[Audio] Tidak ada perangkat audio terdeteksi. Game jalan tanpa suara.");
            }
        }

        /** source = path file / URL .wav; kalau kosong atau gagal, pakai fallback bawaan. */
        void load(String name, String source, byte[] fallback) {
            if (source != null && !source.isBlank()) {
                try (AudioInputStream raw = source.startsWith("http")
                        ? AudioSystem.getAudioInputStream(new URL(source))
                        : AudioSystem.getAudioInputStream(new File(source))) {
                    AudioFormat f = raw.getFormat();
                    AudioFormat pcm = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,
                            f.getSampleRate(), 16, f.getChannels(), f.getChannels() * 2,
                            f.getSampleRate(), false);
                    try (AudioInputStream conv = AudioSystem.getAudioInputStream(pcm, raw)) {
                        data.put(name, conv.readAllBytes());
                        formats.put(name, pcm);
                        return;
                    }
                } catch (Exception ex) {
                    System.err.println("[Audio] '" + name + "' gagal dimuat dari \"" + source + "\": "
                            + ex + " -> pakai bunyi bawaan. Pastikan formatnya WAV.");
                }
            }
            data.put(name, fallback);
            formats.put(name, PCM);
        }

        void play(String name) {
            byte[] d = data.get(name);
            AudioFormat f = formats.get(name);
            if (d == null || f == null) return;
            Thread t = new Thread(() -> {
                try (SourceDataLine line = AudioSystem.getSourceDataLine(f)) {
                    line.open(f);
                    line.start();
                    int len = d.length - d.length % f.getFrameSize();
                    line.write(d, 0, len);
                    line.drain();
                } catch (Exception ex) {
                    if (!warned) {
                        warned = true;
                        System.err.println("[Audio] Gagal memutar suara: " + ex);
                    }
                }
            }, "sfx-" + name);
            t.setDaemon(true);
            t.start();
        }

        /** Nada sederhana dengan fade-out. */
        static byte[] tone(int hz, int ms) {
            int n = (int) (22050 * ms / 1000.0);
            byte[] out = new byte[n * 2];
            for (int i = 0; i < n; i++) {
                double fade = 1.0 - (double) i / n;
                double attack = Math.min(1.0, i / 120.0);
                short v = (short) (Math.sin(2 * Math.PI * hz * i / 22050.0) * 14000 * fade * attack);
                out[2 * i] = (byte) v;
                out[2 * i + 1] = (byte) (v >> 8);
            }
            return out;
        }

        /** Bunyi "buk" saat nabrak: nada rendah yang turun + sedikit noise. */
        static byte[] thud(int ms) {
            int n = (int) (22050 * ms / 1000.0);
            byte[] out = new byte[n * 2];
            Random rnd = new Random(7);
            double phase = 0;
            for (int i = 0; i < n; i++) {
                double t = (double) i / n;
                double fade = (1 - t) * (1 - t);
                phase += 2 * Math.PI * (200 - 140 * t) / 22050.0;
                double s = Math.sin(phase) * 0.8 + (rnd.nextDouble() * 2 - 1) * 0.5 * (1 - t);
                short v = (short) (s * 24000 * fade);
                out[2 * i] = (byte) v;
                out[2 * i + 1] = (byte) (v >> 8);
            }
            return out;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Maze Escape | ES234317 (v3)");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.add(new MazeApp(new GameState(DEMO, new BfsFinder())));
            frame.pack();
            frame.setMinimumSize(new Dimension(520, 420));
            frame.setLocationByPlatform(true);
            frame.setVisible(true);
        });
    }
}
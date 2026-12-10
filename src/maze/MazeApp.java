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
import java.awt.geom.*;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import javax.sound.sampled.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * Maze Escape (versi escape room): keluar dari ruangan sebelum waktu habis.
 * Waktu tiap level = jumlah langkah tercepat + 1 detik.
 * Mode monster: monster muncul acak lalu mengejar pemain (BFS).
 * Sisa 10 detik terakhir ruangan berkedip merah dan alarm berbunyi.
 * Kalau waktu habis atau tertangkap, ruangan meledak lalu muncul GAME OVER.
 */
public final class MazeApp extends JPanel {
    static final Maze DEMO = new Maze("S..#...", ".#.#.#.", "...#.#.", ".#...#E", ".......");
    private static final PathFinder FINDER = new BfsFinder();

    // =====================================================================
    //  INPUT SOUND EFFECT DI SINI
    //  Isi dengan path file lokal ATAU link langsung ke file .wav
    //  Contoh lokal : "sounds/move.wav"   (relatif terhadap folder project)
    //  Contoh link  : "https://situs-kamu.com/move.wav" (harus link langsung ke file .wav)
    //  Kosongkan ("") untuk memakai bunyi bawaan (dibuat lewat kode).
    //  Format harus WAV. MP3 dan link YouTube tidak bisa dipakai langsung.
    // =====================================================================
    static final String SFX_MOVE    = "";   // saat berhasil melangkah
    static final String SFX_BUMP    = "";   // saat nabrak tembok
    static final String SFX_HINT    = "";   // saat Hint dipakai
    static final String SFX_WIN     = "";   // saat sampai di pintu exit
    static final String SFX_RESTART = "";   // saat kembali ke start
    static final String SFX_NEXT    = "";   // saat level baru dimulai
    static final String SFX_TICK    = "";   // beep hitung mundur (10 sampai 4 detik)
    static final String SFX_ALARM   = "";   // beep hitung mundur (3 sampai 0 detik) + monster muncul
    static final String SFX_BOOM    = "";   // saat ruangan meledak
    static final String SFX_OVER    = "";   // saat layar GAME OVER muncul
    // =====================================================================

    // ---- Pengaturan permainan ----
    private static final long HINT_PENALTY_MS = 3_000;     // waktu yang dipotong tiap Hint
    private static final long HINT_SHOW_MS = 4_500;        // lama Hint menyala
    private static final int PANIC_SECONDS = 10;           // mulai alarm dan lampu merah
    private static final long EXPLODE_MS = 2_600;          // lama animasi ledakan

    private static final int T = 56; // ukuran logis satu tile (papan di-skala otomatis)

    /** Waktu = langkah tercepat + 1 detik (route.size() = langkah + 1). */
    private static long budgetMs(GameState s) { return Math.max(5, s.route().size()) * 1000L; }

    // ---- Font: pakai yang pertama tersedia di sistem ----
    private static final String FONT = pick("Baloo 2", "Fredoka", "Comic Sans MS", "Trebuchet MS", "Segoe UI", "Verdana");
    private static final String MONO = pick("Consolas", "Menlo", "DejaVu Sans Mono", Font.MONOSPACED);
    private static final String DISPLAY = pick("Fredoka One", "Baloo 2", "Bungee", "Luckiest Guy", "Chewy",
            "Segoe UI Black", "Trebuchet MS", "Verdana");

    private static String pick(String... names) {
        Set<String> have = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String n : names) if (have.contains(n)) return n;
        return Font.SANS_SERIF;
    }

    private enum Phase { TITLE, PLAYING, WON, EXPLODING, GAME_OVER }

    private final Maze firstMaze;
    private GameState game;
    private int level = 1;
    private Phase phase = Phase.TITLE;

    // waktu
    private long totalMs;       // total waktu level ini (untuk bar)
    private long deadline;      // kapan waktu habis (epoch ms)
    private long frozenLeft;    // sisa waktu saat berhasil keluar
    private long levelStartAt;
    private boolean panic;      // sisa waktu <= PANIC_SECONDS
    private boolean flashOn;    // fase lampu merah sedang menyala

    // hint
    private Cell hint;                         // != null berarti hint sedang aktif
    private List<Cell> hintPath = List.of();   // seluruh rute yang ditampilkan
    private long hintStart, hintUntil;
    private long penaltyAt = -10_000;

    // monster
    private boolean monsterMode, caughtByMonster;
    private Cell monster;
    private double mx, my;
    private long spawnAt, nextMonsterMove, monsterBorn;
    private final Random rng = new Random();

    // statistik satu permainan
    private int runMoves, runHints, levelHints;

    // ledakan
    private long explodeStart;
    private final List<double[]> debris = new ArrayList<>();
    private final List<double[]> blasts = new ArrayList<>();

    private final Board board;
    private final Hud hud = new Hud();
    private final JLabel message = new JLabel("", SwingConstants.CENTER);
    private final SoundFx sfx = new SoundFx();
    private final CardLayout cards = new CardLayout();
    private final JPanel controls = new JPanel(cards);
    private javax.swing.Timer advance;   // jeda sebelum pindah level otomatis
    private final javax.swing.Timer ticker = new javax.swing.Timer(25, e -> tick());

    public MazeApp(GameState initial) {
        super(new BorderLayout(10, 10));
        this.game = initial;
        this.firstMaze = initial.maze();
        this.totalMs = budgetMs(initial);
        this.board = new Board(); // dibuat setelah game terisi
        setBorder(new EmptyBorder(14, 14, 14, 14));

        sfx.load("move", SFX_MOVE, SoundFx.tone(660, 70));
        sfx.load("bump", SFX_BUMP, SoundFx.thud(220));
        sfx.load("hint", SFX_HINT, SoundFx.sweep(500, 1300, 240));
        sfx.load("win", SFX_WIN, SoundFx.concat(SoundFx.tone(523, 90), SoundFx.tone(659, 90),
                SoundFx.tone(784, 90), SoundFx.tone(1046, 320)));
        sfx.load("restart", SFX_RESTART, SoundFx.tone(440, 150));
        sfx.load("next", SFX_NEXT, SoundFx.tone(740, 220));
        sfx.load("tick", SFX_TICK, SoundFx.tone(900, 70));
        sfx.load("alarm", SFX_ALARM, SoundFx.tone(1250, 120));
        sfx.load("boom", SFX_BOOM, SoundFx.boom(1100));
        sfx.load("over", SFX_OVER, SoundFx.concat(SoundFx.tone(392, 170), SoundFx.tone(330, 170),
                SoundFx.tone(262, 170), SoundFx.tone(196, 450)));

        // ---- kartu tombol: judul / bermain / game over ----
        JPanel titleCard = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        titleCard.setOpaque(false);
        GameButton plain = new GameButton("TANPA MONSTER", new Color(40, 170, 100));
        plain.addActionListener(e -> startGame(false));
        GameButton withMon = new GameButton("DENGAN MONSTER", new Color(170, 60, 190));
        withMon.addActionListener(e -> startGame(true));
        titleCard.add(plain);
        titleCard.add(withMon);

        JPanel playCard = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        playCard.setOpaque(false);
        direction(playCard, "\u2191", -1, 0, "UP", "W");
        direction(playCard, "\u2193", 1, 0, "DOWN", "S");
        direction(playCard, "\u2190", 0, -1, "LEFT", "A");
        direction(playCard, "\u2192", 0, 1, "RIGHT", "D");
        GameButton ask = new GameButton("HINT  -3s", new Color(200, 140, 30));
        ask.addActionListener(e -> showHint());
        playCard.add(ask);
        GameButton reset = new GameButton("Ke Start", new Color(110, 90, 170));
        reset.addActionListener(e -> backToStart());
        playCard.add(reset);

        JPanel overCard = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        overCard.setOpaque(false);
        GameButton again = new GameButton("COBA LAGI", new Color(40, 170, 100));
        again.addActionListener(e -> startGame(monsterMode));
        GameButton quit = new GameButton("KELUAR", new Color(190, 60, 60));
        quit.addActionListener(e -> System.exit(0));
        overCard.add(again);
        overCard.add(quit);

        controls.setOpaque(false);
        controls.add(titleCard, "title");
        controls.add(playCard, "play");
        controls.add(overCard, "over");
        cards.show(controls, "title");

        message.setForeground(new Color(235, 235, 245));
        message.setFont(sans(14f));
        JPanel footer = new JPanel(new BorderLayout(0, 8));
        footer.setOpaque(false);
        footer.add(message, BorderLayout.NORTH);
        footer.add(controls, BorderLayout.CENTER);

        add(hud, BorderLayout.NORTH);
        add(board, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);

        // tombol keyboard lain
        bindKey("H", "hint", () -> showHint());
        bindKey("R", "toStart", () -> backToStart());
        bindKey("ENTER", "primary", () -> {
            if (phase == Phase.TITLE || phase == Phase.GAME_OVER) startGame(monsterMode);
        });
        bindKey("1", "noMonster", () -> { if (phase == Phase.TITLE) startGame(false); });
        bindKey("2", "withMonster", () -> { if (phase == Phase.TITLE) startGame(true); });

        draw("Pilih mode: tanpa monster atau dengan monster.");
        ticker.start();
    }

    // ------------------------------------------------------------------
    //  Tombol bergaya game
    // ------------------------------------------------------------------
    private static final class GameButton extends JButton {
        private final Color base;

        GameButton(String text, Color base) {
            super(text);
            this.base = base;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setFocusable(false); // supaya tombol panah keyboard tidak "tertahan" di tombol
            setForeground(Color.WHITE);
            setFont(sans(15f));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            int w = getFontMetrics(getFont()).stringWidth(text) + 36;
            setPreferredSize(new Dimension(Math.max(52, w), 44));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            boolean down = getModel().isArmed(), over = getModel().isRollover();
            Color top = over ? base.brighter() : base;
            Color bottom = base.darker();
            int off = down ? 3 : 0;
            g.setColor(new Color(0, 0, 0, 110));
            g.fillRoundRect(1, 5, w - 2, h - 6, 18, 18);
            g.setPaint(new GradientPaint(0, off, top, 0, h, bottom));
            g.fillRoundRect(0, off, w - 1, h - 6, 18, 18);
            g.setColor(new Color(255, 255, 255, over ? 130 : 80));
            g.drawRoundRect(0, off, w - 2, h - 7, 18, 18);
            label(g, getText(), getFont(), Color.WHITE, w / 2.0, off + (h - 6) / 2.0, true);
            g.dispose();
        }
    }

    private void bindKey(String key, String name, Runnable run) {
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        getActionMap().put(name, new AbstractAction() {
            public void actionPerformed(ActionEvent e) { run.run(); }
        });
    }

    private void direction(JPanel bar, String label, int dr, int dc, String... keys) {
        String name = "move" + dr + "," + dc;
        Action action = new AbstractAction(label) {
            public void actionPerformed(ActionEvent event) {
                if (phase != Phase.PLAYING) return;
                boolean moved = game.move(dr, dc);
                if (moved) {
                    runMoves++;
                    hint = null;
                    board.face(dc);
                    if (game.won()) win();
                    else if (monster != null && monster.equals(game.player())) caught(System.currentTimeMillis());
                    else { sfx.play("move"); draw("Terus cari pintu keluar!"); }
                } else {
                    board.bump(dr, dc);
                    sfx.play("bump");
                    draw("Bonk! Ada tembok.");
                }
            }
        };
        GameButton b = new GameButton(label, new Color(70, 90, 150));
        b.addActionListener(action);
        bar.add(b);
        for (String key : keys) getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        getActionMap().put(name, action);
    }

    // ------------------------------------------------------------------
    //  Alur permainan
    // ------------------------------------------------------------------
    private void startGame(boolean withMonster) {
        stopAdvance();
        monsterMode = withMonster;
        level = 1;
        runMoves = 0;
        runHints = 0;
        game = new GameState(firstMaze, FINDER);
        beginLevel();
    }

    private void loadLevel(int n) {
        stopAdvance();
        level = n;
        game = new GameState(generate(n), FINDER);
        beginLevel();
    }

    private void beginLevel() {
        long now = System.currentTimeMillis();
        totalMs = budgetMs(game);
        deadline = now + totalMs;
        levelStartAt = now;
        hint = null;
        hintPath = List.of();
        levelHints = 0;
        panic = false;
        flashOn = false;
        debris.clear();
        blasts.clear();
        monster = null;
        caughtByMonster = false;
        spawnAt = now + 2000 + rng.nextInt(4000);
        phase = Phase.PLAYING;
        board.reload();
        sfx.play("next");
        cards.show(controls, "play");
        draw(level == 1 ? "Cari pintu exit sebelum waktu habis!"
                : "Level " + level + "! Maze baru, waktu " + totalMs / 1000 + " detik.");
    }

    private void backToStart() {
        if (phase != Phase.PLAYING) return;
        game.reset();
        hint = null;
        board.snap();
        if (monster != null && monster.equals(game.player())) { caught(System.currentTimeMillis()); return; }
        sfx.play("restart");
        draw("Kembali ke start. Waktu tetap berjalan!");
    }

    private void win() {
        phase = Phase.WON;
        frozenLeft = Math.max(0, deadline - System.currentTimeMillis());
        hint = null;
        monster = null;
        panic = false;
        flashOn = false;
        sfx.play("win");
        draw("KELUAR! Sisa waktu " + clock(frozenLeft) + ". Level berikutnya segera dimulai...");
        stopAdvance();
        advance = new javax.swing.Timer(2000, e -> loadLevel(level + 1));
        advance.setRepeats(false);
        advance.start();
    }

    private void stopAdvance() {
        if (advance != null) advance.stop();
    }

    private void showHint() {
        if (phase != Phase.PLAYING) return;
        long now = System.currentTimeMillis();
        if (hint != null) { draw("Hint masih menyala, ikuti jejak kaki kucing!"); return; }
        if (deadline - now <= HINT_PENALTY_MS) {
            sfx.play("bump");
            draw("Sisa waktu kurang dari 3 detik. Hint tidak bisa dipakai!");
            return;
        }
        List<Cell> route = game.route();
        if (route.size() <= 1) { draw("Exit tidak terjangkau!"); return; }
        hint = route.get(1);
        hintPath = route;
        hintStart = now;
        hintUntil = now + HINT_SHOW_MS;
        deadline -= HINT_PENALTY_MS;      // setiap Hint memotong 3 detik
        penaltyAt = now;
        runHints++;
        levelHints++;
        sfx.play("hint");
        draw("Hint menyala 4,5 detik. Waktu dipotong 3 detik!");
    }

    private void explode(long now) {
        phase = Phase.EXPLODING;
        explodeStart = now;
        hint = null;
        panic = false;
        flashOn = false;
        buildBlast();
        sfx.play("boom");
        draw("BOOOM!");
    }

    private void gameOver() {
        phase = Phase.GAME_OVER;
        sfx.play("over");
        cards.show(controls, "over");
        draw(caughtByMonster ? "Kamu ditangkap monster!" : "Waktu habis! Ruangan meledak.");
    }

    /** Dipanggil tiap 25 ms: menjalankan waktu, alarm, monster, dan animasi. */
    private void tick() {
        long now = System.currentTimeMillis();
        board.step();
        if (phase == Phase.PLAYING) {
            if (hint != null && now >= hintUntil) hint = null;   // hint hilang sendiri
            long left = deadline - now;
            if (left <= 0) {
                explode(now);
            } else {
                panic = left <= PANIC_SECONDS * 1000L;
                boolean on = panic && ((left / 250) % 2 == 1);   // kedip tiap 0,25 detik
                if (on && !flashOn) sfx.play(left <= 3000 ? "alarm" : "tick");
                flashOn = on;
                if (monsterMode) updateMonster(now);
            }
        } else if (phase == Phase.EXPLODING && now - explodeStart >= EXPLODE_MS) {
            gameOver();
        }
        repaint();
    }

    // ------------------------------------------------------------------
    //  Monster
    // ------------------------------------------------------------------
    private long monsterStepMs() { return Math.max(650, 1300 - 60L * (level - 1)); }

    private void updateMonster(long now) {
        if (monster == null) {
            if (now >= spawnAt) spawnMonster(now);
            return;
        }
        if (now < nextMonsterMove) return;
        nextMonsterMove = now + monsterStepMs();
        List<Cell> r = FINDER.path(game.maze(), monster, game.player());
        if (r.size() > 1) monster = r.get(1);
        if (monster.equals(game.player())) caught(now);
    }

    private void spawnMonster(long now) {
        Maze m = game.maze();
        Cell p = game.player();
        List<Cell> far = new ArrayList<>(), any = new ArrayList<>();
        for (int r = 0; r < m.height(); r++) {
            for (int c = 0; c < m.width(); c++) {
                Cell q = new Cell(r, c);
                if (!m.open(q) || q.equals(p) || q.equals(m.exit())) continue;
                any.add(q);
                if (Math.abs(r - p.row()) + Math.abs(c - p.col()) >= 4) far.add(q);
            }
        }
        List<Cell> pool = far.isEmpty() ? any : far;
        if (pool.isEmpty()) return;
        monster = pool.get(rng.nextInt(pool.size()));
        mx = monster.col() * T;
        my = monster.row() * T;
        monsterBorn = now;
        nextMonsterMove = now + 900;
        sfx.play("alarm");
        draw("Monster muncul! Lari!");
    }

    private void caught(long now) {
        caughtByMonster = true;
        explode(now);
        draw("Ditangkap monster!");
    }

    private long timeLeftMs() {
        switch (phase) {
            case PLAYING: return Math.max(0, deadline - System.currentTimeMillis());
            case WON: return frozenLeft;
            case TITLE: return totalMs;
            default: return 0;
        }
    }

    private static String clock(long ms) {
        long s = (ms + 999) / 1000;
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    private void draw(String feedback) {
        message.setText(feedback);
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setPaint(new GradientPaint(0, 0, new Color(18, 20, 36), 0, getHeight(), new Color(36, 24, 56)));
        g.fillRect(0, 0, getWidth(), getHeight());
        if (panic) {   // seluruh jendela ikut berkedip merah
            g.setColor(flashOn ? new Color(200, 0, 0, 120) : new Color(120, 0, 0, 50));
            g.fillRect(0, 0, getWidth(), getHeight());
        }
        g.dispose();
    }

    // ------------------------------------------------------------------
    //  Persiapan ledakan: bola api dan serpihan
    // ------------------------------------------------------------------
    private void buildBlast() {
        Maze m = game.maze();
        double w = m.width() * T, h = m.height() * T;
        Random r = new Random();
        debris.clear();
        blasts.clear();
        blasts.add(new double[]{w / 2, h / 2, 0, Math.hypot(w, h) * 0.55});
        for (int i = 0; i < 7; i++) {
            blasts.add(new double[]{r.nextDouble() * w, r.nextDouble() * h, r.nextDouble() * 0.5,
                    60 + r.nextDouble() * 90});
        }
        for (int i = 0; i < 110; i++) {
            double x = r.nextDouble() * w, y = r.nextDouble() * h;
            double dx = x - w / 2, dy = y - h / 2;
            double len = Math.max(1, Math.hypot(dx, dy));
            double sp = 250 + r.nextDouble() * 750;
            debris.add(new double[]{x, y, dx / len * sp, dy / len * sp - 250,
                    5 + r.nextDouble() * 14, r.nextDouble() * 6.28, (r.nextDouble() - 0.5) * 14, r.nextInt(4)});
        }
    }

    // ------------------------------------------------------------------
    //  Maze acak
    // ------------------------------------------------------------------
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

    // ------------------------------------------------------------------
    //  Alat gambar bersama
    // ------------------------------------------------------------------
    private static int al(double v) { return (int) Math.max(0, Math.min(255, v)); }

    private static Font sans(float size) { return new Font(FONT, Font.BOLD, 12).deriveFont(size); }

    private static Font mono(float size) { return new Font(MONO, Font.BOLD, 12).deriveFont(size); }

    private static Font display(float size) { return new Font(DISPLAY, Font.BOLD, 12).deriveFont(size); }

    /** Teks rata tengah di (cx, cy), opsional dengan bayangan. */
    private static void label(Graphics2D g, String s, Font f, Color c, double cx, double cy, boolean shadow) {
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        float x = (float) (cx - fm.stringWidth(s) / 2.0);
        float y = (float) (cy + (fm.getAscent() - fm.getDescent()) / 2.0);
        if (shadow) {
            g.setColor(new Color(0, 0, 0, Math.min(200, c.getAlpha())));
            g.drawString(s, x + f.getSize2D() * 0.04f, y + f.getSize2D() * 0.06f);
        }
        g.setColor(c);
        g.drawString(s, x, y);
    }

    /** Seperti label, tapi mengecilkan huruf kalau teks lebih lebar dari maxW. */
    private static void labelFit(Graphics2D g, String s, float size, Color c, double cx, double cy,
                                 boolean shadow, double maxW) {
        float fs = size;
        while (fs > 9f && g.getFontMetrics(sans(fs)).stringWidth(s) > maxW) fs -= 1f;
        label(g, s, sans(fs), c, cx, cy, shadow);
    }

    /** Judul bergaya game: isi emas, garis tepi gelap. */
    private static void title(Graphics2D g, String s, float size, double cx, double cy, double maxW) {
        float fs = size;
        Shape sh;
        Rectangle2D b;
        while (true) {
            sh = display(fs).createGlyphVector(g.getFontRenderContext(), s).getOutline();
            b = sh.getBounds2D();
            if (b.getWidth() <= maxW || fs <= 12f) break;
            fs -= 2f;
        }
        AffineTransform old = g.getTransform();
        g.translate(cx - b.getCenterX(), cy - b.getCenterY());
        g.setStroke(new BasicStroke(Math.max(3f, fs * 0.14f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(0, 0, 0, 120));
        g.translate(0, fs * 0.08);
        g.draw(sh);
        g.translate(0, -fs * 0.08);
        g.setColor(new Color(90, 45, 10));
        g.draw(sh);
        g.setPaint(new GradientPaint(0, (float) b.getMinY(), new Color(255, 236, 130),
                0, (float) b.getMaxY(), new Color(255, 160, 40)));
        g.fill(sh);
        g.setTransform(old);
    }

    // ------------------------------------------------------------------
    //  Panel atas (HUD): level, timer, bar waktu, langkah, hint
    // ------------------------------------------------------------------
    private final class Hud extends JPanel {
        Hud() {
            setOpaque(false);
            setPreferredSize(new Dimension(100, 82));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            long now = System.currentTimeMillis();
            long left = timeLeftMs();
            double frac = totalMs <= 0 ? 0 : Math.max(0, Math.min(1, left / (double) totalMs));
            boolean urgent = phase == Phase.PLAYING && left <= PANIC_SECONDS * 1000L;
            boolean low = phase == Phase.PLAYING && left <= 5_000;
            boolean boom = phase == Phase.EXPLODING || phase == Phase.GAME_OVER;
            Color accent = boom ? new Color(255, 80, 70)
                    : urgent ? (flashOn ? new Color(255, 80, 70) : new Color(190, 40, 40))
                    : low ? new Color(255, 190, 60) : new Color(90, 230, 150);

            g.setColor(new Color(10, 12, 24, 235));
            g.fillRoundRect(0, 0, w - 1, h - 1, 22, 22);
            g.setStroke(new BasicStroke(2.5f));
            g.setColor(urgent ? accent : new Color(80, 90, 140));
            g.drawRoundRect(1, 1, w - 3, h - 3, 22, 22);

            // lencana level
            g.setPaint(new GradientPaint(0, 12, new Color(255, 214, 90), 0, h - 12, new Color(220, 150, 30)));
            g.fillRoundRect(16, 14, 112, h - 28, 16, 16);
            label(g, "LEVEL", sans(12f), new Color(110, 65, 0), 72, 29, false);
            label(g, String.valueOf(level), sans(28f), new Color(70, 40, 0), 72, 51, false);

            // timer besar
            String t = clock(left);
            double pulse = urgent && flashOn ? 1.0 : 0.0;
            label(g, t, mono(40f + (float) pulse * 4f), accent, w / 2.0, 30, false);

            // bar waktu
            int bw = Math.max(80, Math.min(420, w - 330));
            int bx = (w - bw) / 2, by = h - 27;
            g.setColor(new Color(40, 44, 70));
            g.fillRoundRect(bx, by, bw, 12, 12, 12);
            g.setColor(accent);
            g.fillRoundRect(bx, by, (int) Math.max(0, bw * frac), 12, 12, 12);
            g.setColor(new Color(255, 255, 255, 60));
            g.drawRoundRect(bx, by, bw, 12, 12, 12);

            // statistik kanan
            double rx = w - 88;
            label(g, "LANGKAH  " + game.moves(), sans(14f), new Color(215, 220, 245), rx, 27, false);
            label(g, "HINT  " + levelHints, sans(14f), new Color(255, 205, 100), rx, 54, false);

            // tulisan "-3 DETIK" yang melayang saat Hint dipakai
            long age = now - penaltyAt;
            if (age >= 0 && age < 1500) {
                double p = age / 1500.0;
                label(g, "-3 DETIK", sans(18f), new Color(255, 90, 80, al(255 * (1 - p))),
                        w / 2.0 + 150, 28 - p * 14, true);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------
    //  Papan permainan: digambar manual, di-skala mengikuti ukuran jendela
    // ------------------------------------------------------------------
    private final class Board extends JPanel {
        private double px, py;                 // posisi kucing (koordinat logis)
        private int faceX = 1;                 // arah hadap: -1 kiri, 1 kanan
        private long bumpAt = -1;              // waktu terakhir nabrak
        private int bumpDr, bumpDc;            // arah tabrakan
        private Cell bumpCell;                 // petak yang ditabrak
        private final long born = System.currentTimeMillis();

        Board() {
            setPreferredSize(new Dimension(760, 520));
            setMinimumSize(new Dimension(300, 240));
            setOpaque(false);
            reload();
        }

        /** Dipanggil saat game diganti (maze baru). */
        void reload() {
            bumpAt = -1;
            bumpCell = null;
            faceX = 1;
            snap();
            repaint();
        }

        void snap() {
            px = game.player().col() * T;
            py = game.player().row() * T;
        }

        /** Gerak halus kucing dan monster menuju petaknya. */
        void step() {
            double tx = game.player().col() * T, ty = game.player().row() * T;
            px += (tx - px) * 0.35;
            py += (ty - py) * 0.35;
            if (Math.abs(tx - px) < 0.5) px = tx;
            if (Math.abs(ty - py) < 0.5) py = ty;
            if (monster != null) {
                mx += (monster.col() * T - mx) * 0.2;
                my += (monster.row() * T - my) * 0.2;
            }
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
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Maze maze = game.maze();
            long now = System.currentTimeMillis();
            double time = (now - born) / 1000.0;
            double mw = maze.width() * T, mh = maze.height() * T;

            // skala otomatis: papan memenuhi panel dan selalu di tengah
            double scale = Math.max(0.05, Math.min((getWidth() - 44) / mw, (getHeight() - 44) / mh));
            double offX = (getWidth() - mw * scale) / 2, offY = (getHeight() - mh * scale) / 2;

            // getaran: kuat saat meledak, halus saat lampu merah menyala
            double shakeX = 0, shakeY = 0;
            if (phase == Phase.EXPLODING) {
                double et = (now - explodeStart) / 1000.0;
                double amp = 16 * Math.max(0, 1 - et / 2.0);
                shakeX = Math.sin(et * 91) * amp;
                shakeY = Math.cos(et * 73) * amp;
            } else if (panic && flashOn) {
                shakeX = Math.sin(time * 80) * 1.5;
                shakeY = Math.cos(time * 70) * 1.5;
            }

            Graphics2D w = (Graphics2D) g.create();
            w.translate(offX + shakeX, offY + shakeY);
            w.scale(scale, scale);
            drawRoom(w, maze, now, time);
            w.dispose();

            overlays(g, now, time);
            g.dispose();
        }

        private void drawRoom(Graphics2D w, Maze maze, long now, double time) {
            double mw = maze.width() * T, mh = maze.height() * T;
            // bingkai ruangan
            w.setColor(new Color(0, 0, 0, 120));
            w.fill(new RoundRectangle2D.Double(-6, 4, mw + 12, mh + 14, 28, 28));
            w.setColor(new Color(78, 66, 112));
            w.fill(new RoundRectangle2D.Double(-12, -12, mw + 24, mh + 24, 26, 26));
            w.setColor(new Color(30, 26, 48));
            w.fill(new RoundRectangle2D.Double(-6, -6, mw + 12, mh + 12, 10, 10));

            double bumpT = bumpAt < 0 ? 1 : (now - bumpAt) / 260.0;
            for (int r = 0; r < maze.height(); r++) {
                for (int c = 0; c < maze.width(); c++) {
                    Cell p = new Cell(r, c);
                    int x = c * T, y = r * T;
                    if (!maze.open(p)) {
                        wall(w, x, y, r, c);
                        if (bumpT < 1 && p.equals(bumpCell)) {   // tembok berkedip merah
                            w.setColor(new Color(255, 70, 70, al(150 * (1 - bumpT))));
                            w.fillRect(x, y, T, T);
                        }
                        continue;
                    }
                    floor(w, x, y, r, c);
                    if (p.equals(maze.start())) startPad(w, x, y);
                    if (p.equals(maze.exit())) door(w, x, y, game.won(), time);
                }
            }

            if (hint != null && phase == Phase.PLAYING) hintFx(w, hintPath, now);

            double et = (now - explodeStart) / 1000.0;
            boolean blownAway = (phase == Phase.EXPLODING || phase == Phase.GAME_OVER) && et > 0.1;
            if (!blownAway) {
                if (monster != null) monsterFx(w, mx, my, time, now);
                cat(w, px, py, time, bumpT);
            }
            if (phase == Phase.EXPLODING || phase == Phase.GAME_OVER) explosionFx(w, maze, et);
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

        /** Pintu exit: bercahaya hijau supaya mudah dicari, terbuka terang saat menang. */
        private void door(Graphics2D g, int x, int y, boolean open, double time) {
            if (open) {
                g.setColor(new Color(255, 230, 120, al(90 + 60 * Math.sin(time * 6))));
                g.fillOval(x - 2, y - 2, T + 4, T + 4);
            } else {
                g.setColor(new Color(110, 255, 170, al(55 + 40 * Math.sin(time * 3))));
                g.fillOval(x - 4, y - 4, T + 8, T + 8);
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

        /** Jejak kaki kucing di sepanjang rute terpendek, muncul berurutan. */
        private void hintFx(Graphics2D g, List<Cell> path, long now) {
            long age = now - hintStart, remain = hintUntil - now;
            double fade = Math.max(0, Math.min(1, Math.min(age / 250.0, remain / 500.0)));
            for (int i = 1; i < path.size(); i++) {
                Cell a = path.get(i - 1), b = path.get(i);
                double pop = Math.max(0, Math.min(1, (age - i * 40) / 200.0));
                if (pop <= 0) continue;
                double ang = Math.atan2(b.row() - a.row(), b.col() - a.col());
                AffineTransform old = g.getTransform();
                g.translate(b.col() * T + T / 2.0, b.row() * T + T / 2.0);
                g.rotate(ang);
                g.translate(0, (i % 2 == 0 ? 1 : -1) * 6);   // kiri-kanan bergantian
                g.scale(pop, pop);
                g.setColor(new Color(150, 85, 50, al(235 * fade)));
                g.fill(new Ellipse2D.Double(-10, -7, 15, 14));                 // telapak
                double[][] toes = {{8, -8}, {12, -3}, {12, 3}, {8, 8}};
                for (double[] t : toes) g.fill(new Ellipse2D.Double(t[0] - 3.2, t[1] - 3.2, 6.4, 6.4));
                g.setTransform(old);
            }
        }

        /** Monster ungu bertanduk dengan mata merah. */
        private void monsterFx(Graphics2D g, double x, double y, double time, long now) {
            double pop = Math.min(1, (now - monsterBorn) / 400.0);
            AffineTransform old = g.getTransform();
            g.translate(x + T / 2.0, y + T / 2.0 + Math.sin(time * 9) * 2);
            g.scale(pop, pop);
            g.setColor(new Color(190, 50, 240, al(70 + 40 * Math.sin(time * 6))));
            g.fill(new Ellipse2D.Double(-27, -25, 54, 54));
            g.setColor(new Color(85, 30, 140));
            g.fill(new Ellipse2D.Double(-18, -16, 36, 34));
            g.fillPolygon(new int[]{-16, -9, -15}, new int[]{-8, -14, -26}, 3);   // tanduk
            g.fillPolygon(new int[]{16, 9, 15}, new int[]{-8, -14, -26}, 3);
            g.setColor(Color.WHITE);
            g.fill(new Ellipse2D.Double(-12, -9, 10, 11));
            g.fill(new Ellipse2D.Double(2, -9, 10, 11));
            g.setColor(new Color(220, 30, 30));
            g.fill(new Ellipse2D.Double(-8, -5, 5, 6));
            g.fill(new Ellipse2D.Double(4, -5, 5, 6));
            g.setColor(Color.WHITE);
            g.fillPolygon(new int[]{-10, -6, -2, 2, 6, 10, 0}, new int[]{7, 13, 7, 13, 7, 13, 5}, 7);   // gigi
            g.setTransform(old);
        }

        /** Bola api, gelombang kejut, dan serpihan saat ruangan meledak. */
        private void explosionFx(Graphics2D g, Maze maze, double t) {
            double w = maze.width() * T, h = maze.height() * T;

            for (double[] b : blasts) {
                double lt = t - b[2];
                if (lt <= 0) continue;
                double p = Math.min(1, lt / 1.0);
                double r = b[3] * (1 - (1 - p) * (1 - p));
                double fade = 1 - p * p;
                if (r < 2 || fade <= 0.01) continue;
                g.setPaint(new RadialGradientPaint(new Point2D.Float((float) b[0], (float) b[1]), (float) r,
                        new float[]{0f, 0.35f, 0.7f, 1f},
                        new Color[]{new Color(255, 255, 230, al(255 * fade)),
                                    new Color(255, 200, 60, al(235 * fade)),
                                    new Color(235, 80, 20, al(170 * fade)),
                                    new Color(120, 20, 10, 0)}));
                g.fill(new Ellipse2D.Double(b[0] - r, b[1] - r, r * 2, r * 2));
            }

            double sp = Math.min(1, t / 1.1);
            if (sp < 1) {
                double r = sp * Math.hypot(w, h) * 0.7;
                g.setStroke(new BasicStroke((float) (4 + 12 * (1 - sp))));
                g.setColor(new Color(255, 240, 200, al(220 * (1 - sp))));
                g.draw(new Ellipse2D.Double(w / 2 - r, h / 2 - r, 2 * r, 2 * r));
            }

            Color[] cols = {new Color(120, 82, 78), new Color(90, 60, 60),
                            new Color(255, 150, 40), new Color(40, 30, 30)};
            for (double[] d : debris) {
                double fade = t < 1.6 ? 1 : Math.max(0, 1 - (t - 1.6) / 0.9);
                if (fade <= 0) continue;
                double qx = d[0] + d[2] * t, qy = d[1] + d[3] * t + 520 * t * t;
                Color c = cols[(int) d[7]];
                AffineTransform old = g.getTransform();
                g.translate(qx, qy);
                g.rotate(d[5] + d[6] * t);
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), al(255 * fade)));
                g.fill(new Rectangle2D.Double(-d[4] / 2, -d[4] / 2, d[4], d[4]));
                g.setTransform(old);
            }
        }

        /** Lapisan layar penuh: lampu merah, kilat ledakan, judul, game over. */
        private void overlays(Graphics2D g, long now, double time) {
            int W = getWidth(), H = getHeight();

            if (phase == Phase.PLAYING && panic) {
                float rad = (float) Math.hypot(W, H) * 0.65f;
                int edge = flashOn ? 200 : 70;
                g.setPaint(new RadialGradientPaint(new Point2D.Float(W / 2f, H / 2f), rad,
                        new float[]{0.4f, 1f},
                        new Color[]{new Color(255, 0, 0, 0), new Color(255, 0, 0, edge)}));
                g.fillRect(0, 0, W, H);
                if (flashOn) {
                    g.setColor(new Color(255, 0, 0, 60));
                    g.fillRect(0, 0, W, H);
                }
                long secs = (timeLeftMs() + 999) / 1000;
                label(g, String.valueOf(secs), mono(Math.min(W, H) * 0.7f),
                        new Color(255, 255, 255, flashOn ? 70 : 28), W / 2.0, H / 2.0, false);
            }

            if (phase == Phase.PLAYING && now - levelStartAt < 1500) {   // banner awal level
                double p = (now - levelStartAt) / 1500.0;
                int a = al(255 * (1 - p * p));
                float big = Math.min(W / 8f, H / 5f);
                label(g, "LEVEL " + level, sans(big), new Color(255, 214, 90, a), W / 2.0, H * 0.42, true);
                label(g, "Waktu " + totalMs / 1000 + " detik", sans(big * 0.38f),
                        new Color(235, 240, 255, a), W / 2.0, H * 0.56, true);
            }

            if (phase == Phase.WON) {
                g.setColor(new Color(20, 80, 50, 110));
                g.fillRect(0, 0, W, H);
                float big = Math.min(W / 7f, H / 4.5f);
                label(g, "KELUAR!", sans(big), new Color(120, 255, 170), W / 2.0, H * 0.42, true);
                label(g, "Sisa waktu " + clock(frozenLeft), sans(big * 0.38f),
                        new Color(235, 255, 240), W / 2.0, H * 0.58, true);
            }

            if (phase == Phase.EXPLODING || phase == Phase.GAME_OVER) {
                double et = (now - explodeStart) / 1000.0;
                double flash = Math.max(0, 1 - et / 0.4);
                if (flash > 0) {
                    g.setColor(new Color(255, 255, 255, al(255 * flash)));
                    g.fillRect(0, 0, W, H);
                }
                double dark = phase == Phase.GAME_OVER ? 1 : Math.max(0, Math.min(1, (et - 1.2) / 1.2));
                g.setColor(new Color(0, 0, 0, al(190 * dark)));
                g.fillRect(0, 0, W, H);
            }

            if (phase == Phase.GAME_OVER) {
                float big = Math.min(W / 7f, H / 4.5f);
                title(g, "GAME OVER", big, W / 2.0, H * 0.32, W * 0.85);
                labelFit(g, caughtByMonster ? "Monster menangkapmu sebelum sempat keluar!"
                                : "Ruangan meledak sebelum kamu sempat keluar!", Math.max(14f, big * 0.3f),
                        new Color(255, 225, 220), W / 2.0, H * 0.48, true, W * 0.92);
                labelFit(g, "Sampai level " + level + "   |   " + runMoves + " langkah   |   " + runHints + " hint",
                        Math.max(13f, big * 0.26f), new Color(200, 205, 230), W / 2.0, H * 0.58, true, W * 0.92);
                label(g, "Mau coba lagi?", sans(big * 0.5f),
                        new Color(255, 214, 90, al(190 + 65 * Math.sin(time * 4))), W / 2.0, H * 0.76, true);
            }

            if (phase == Phase.TITLE) {
                g.setColor(new Color(8, 8, 20, 215));
                g.fillRect(0, 0, W, H);
                float big = Math.min(W / 6f, H / 3.5f);
                title(g, "MAZE ESCAPE", big, W / 2.0, H * 0.28, W * 0.85);
                labelFit(g, "Kabur sebelum waktu habis!", Math.max(16f, big * 0.3f),
                        new Color(235, 235, 250), W / 2.0, H * 0.46, true, W * 0.9);
                float small = Math.max(13f, big * 0.2f);
                labelFit(g, "Panah / WASD jalan    H hint    R ke start", small,
                        new Color(190, 200, 230), W / 2.0, H * 0.60, false, W * 0.9);
                labelFit(g, "Waktu = langkah tercepat + 1 detik", small,
                        new Color(255, 205, 100), W / 2.0, H * 0.68, false, W * 0.9);
                label(g, "Pilih mode di bawah  (1 / 2)", sans(Math.max(15f, big * 0.24f)),
                        new Color(120, 240, 160, al(150 + 105 * Math.sin(time * 4))), W / 2.0, H * 0.86, true);
            }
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

        private static void put(byte[] out, int i, double sample) {
            short v = (short) Math.max(-32768, Math.min(32767, sample));
            out[2 * i] = (byte) v;
            out[2 * i + 1] = (byte) (v >> 8);
        }

        /** Nada sederhana dengan fade-out. */
        static byte[] tone(int hz, int ms) {
            int n = (int) (22050 * ms / 1000.0);
            byte[] out = new byte[n * 2];
            for (int i = 0; i < n; i++) {
                double fade = 1.0 - (double) i / n;
                double attack = Math.min(1.0, i / 120.0);
                put(out, i, Math.sin(2 * Math.PI * hz * i / 22050.0) * 14000 * fade * attack);
            }
            return out;
        }

        /** Nada yang frekuensinya naik atau turun (efek hint). */
        static byte[] sweep(int fromHz, int toHz, int ms) {
            int n = (int) (22050 * ms / 1000.0);
            byte[] out = new byte[n * 2];
            double phase = 0;
            for (int i = 0; i < n; i++) {
                double t = (double) i / n;
                phase += 2 * Math.PI * (fromHz + (toHz - fromHz) * t) / 22050.0;
                double env = Math.min(1.0, i / 100.0) * (1 - t * 0.6);
                put(out, i, Math.sin(phase) * 13000 * env);
            }
            return out;
        }

        /** Menyambung beberapa bunyi menjadi satu. */
        static byte[] concat(byte[]... parts) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            for (byte[] p : parts) o.write(p, 0, p.length);
            return o.toByteArray();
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
                put(out, i, s * 24000 * fade);
            }
            return out;
        }

        /** Ledakan: noise rendah yang meredam + dentuman nada turun. */
        static byte[] boom(int ms) {
            int n = (int) (22050 * ms / 1000.0);
            byte[] out = new byte[n * 2];
            Random rnd = new Random(11);
            double lp = 0, phase = 0;
            for (int i = 0; i < n; i++) {
                double t = (double) i / n;
                double env = Math.min(1.0, i / 60.0) * Math.pow(1 - t, 2);
                lp += ((rnd.nextDouble() * 2 - 1) - lp) * 0.12;
                phase += 2 * Math.PI * (95 - 65 * t) / 22050.0;
                put(out, i, (lp * 1.9 + Math.sin(phase) * 0.9) * env * 26000);
            }
            return out;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Maze Escape | ES234317");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.add(new MazeApp(new GameState(DEMO, FINDER)));
            frame.pack();
            frame.setMinimumSize(new Dimension(700, 620));
            frame.setLocationByPlatform(true);
            frame.setVisible(true);
        });
    }
}
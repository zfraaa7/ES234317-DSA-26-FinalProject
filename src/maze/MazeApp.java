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
 * Sisa 10 detik terakhir ruangan berkedip merah dan alarm berbunyi.
 * Kalau waktu habis atau tertangkap, arena runtuh, karakter jatuh, lalu muncul GAME OVER.
 * Karakter bisa dipilih: kucing atau tikus (tema dapur, hint berupa jejak keju).
 */
@SuppressWarnings("serial")   // JPanel bersifat Serializable, tapi game ini tidak pernah diserialisasi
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
    static final String SFX_ALARM   = "";   // beep hitung mundur (3 sampai 0 detik)
    static final String SFX_BOOM    = "";   // saat arena runtuh (gemuruh)
    static final String SFX_FALL    = "";   // saat karakter jatuh ke jurang
    static final String SFX_OVER    = "";   // saat layar GAME OVER muncul

    // ---- Backsound (diputar berulang / loop) ----
    static final String MUSIC_GAME  = "";   // musik latar saat bermain
    static final String MUSIC_OVER  = "";   // musik khusus layar GAME OVER
    // =====================================================================

    // ---- Pengaturan permainan ----
    private static final long HINT_PENALTY_MS = 3_000;     // waktu yang dipotong tiap Hint
    private static final long HINT_SHOW_MS = 4_500;        // lama Hint menyala
    private static final int PANIC_SECONDS = 10;           // mulai alarm dan lampu merah
    private static final long FALL_MS = 3_000;             // lama animasi arena runtuh
    private static final double HERO_HANG = 0.4;           // karakter kaget ("!") sebentar sebelum jatuh, ala kartun

    private static final int T = 56; // ukuran logis satu tile (papan di-skala otomatis)
    private static final Color WALL_WHITE = new Color(252, 248, 240);   // warna tembok labirin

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

    private enum Phase { TITLE, PLAYING, WON, FALLING, GAME_OVER }

    /** Karakter yang bisa dipilih. Tikus punya tema arena sendiri dan hint berupa keju. */
    private enum Hero {
        CAT("KUCING"), MOUSE("TIKUS");
        final String label;
        Hero(String label) { this.label = label; }
    }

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


    // statistik satu permainan
    private int runMoves, runHints, levelHints;
    private int targetMoves;   // langkah terpendek dari start ke exit (BFS), dihitung tiap level
    private static final int MAX_LIVES = 3;
    private int lives = MAX_LIVES;
    private long lastHitAt, wonAt;

    /** Langkah terpendek dari start; 0 kalau exit tidak terjangkau. */
    private static int shortestFromStart(GameState s) {
        return Math.max(0, FINDER.path(s.maze(), s.maze().start(), s.maze().exit()).size() - 1);
    }

    // arena runtuh
    private long fallStart;
    private double[][] fallDelay;   // kapan tiap petak mulai jatuh (detik sejak runtuh dimulai)
    private double[][] fallSpin;    // arah putaran tiap petak saat jatuh
    private boolean fallSfxDone;    // bunyi "jatuh" karakter sudah diputar

    // karakter
    private Hero hero = Hero.CAT;
    private GameButton hintButton;
    private Hero hover;            // karakter yang sedang disorot mouse di menu awal
    private JPanel footer;

    // musik
    private boolean musicOn = true;
    private javax.swing.Timer overMusicDelay;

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
        this.targetMoves = shortestFromStart(initial);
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
        sfx.load("boom", SFX_BOOM, SoundFx.rumble(1700));
        sfx.load("fall", SFX_FALL, SoundFx.fallWhistle(1000));
        sfx.load("music-game", MUSIC_GAME, SoundFx.gameMusic());
        sfx.load("music-over", MUSIC_OVER, SoundFx.gameOverMusic());
        sfx.load("over", SFX_OVER, SoundFx.concat(SoundFx.tone(392, 170), SoundFx.tone(330, 170),
                SoundFx.tone(262, 170), SoundFx.tone(196, 450)));

        // ---- kartu tombol: judul / bermain / game over ----
        JPanel titleCard = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        titleCard.setOpaque(false);
        JPanel playCard = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        playCard.setOpaque(false);
        direction(playCard, "\u2191", -1, 0, "UP", "W");
        direction(playCard, "\u2193", 1, 0, "DOWN", "S");
        direction(playCard, "\u2190", 0, -1, "LEFT", "A");
        direction(playCard, "\u2192", 0, 1, "RIGHT", "D");
        hintButton = new GameButton("HINT  -3s", new Color(200, 140, 30));
        hintButton.addActionListener(e -> showHint());
        playCard.add(hintButton);
        GameButton reset = new GameButton("Ke Start", new Color(110, 90, 170));
        reset.addActionListener(e -> backToStart());
        playCard.add(reset);

        JPanel overCard = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        overCard.setOpaque(false);
        GameButton again = new GameButton("COBA LAGI", new Color(40, 170, 100));
        again.addActionListener(e -> startGame(hero));
        GameButton menu = new GameButton("GANTI KARAKTER", new Color(70, 90, 150));
        menu.addActionListener(e -> toTitle());
        GameButton quit = new GameButton("KELUAR", new Color(190, 60, 60));
        quit.addActionListener(e -> System.exit(0));
        overCard.add(again);
        overCard.add(menu);
        overCard.add(quit);

        JPanel wonCard = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        wonCard.setOpaque(false);
        GameButton nextBtn = new GameButton("LANJUT", new Color(40, 170, 100));
        nextBtn.addActionListener(e -> nextLevel());
        GameButton backBtn = new GameButton("KEMBALI", new Color(70, 90, 150));
        backBtn.addActionListener(e -> toTitle());
        GameButton redoBtn = new GameButton("ULANG", new Color(214, 150, 30));
        redoBtn.addActionListener(e -> retryLevel());
        wonCard.add(nextBtn); wonCard.add(backBtn); wonCard.add(redoBtn);

        controls.setOpaque(false);
        controls.add(titleCard, "title");
        controls.add(playCard, "play");
        controls.add(overCard, "over");
        controls.add(wonCard, "won");   // taruh di samping controls.add(overCard, "over");
        cards.show(controls, "title");
        

        message.setForeground(new Color(235, 235, 245));
        message.setFont(sans(14f));
        footer = new JPanel(new BorderLayout(0, 8));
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
        if (phase == Phase.TITLE || phase == Phase.GAME_OVER) startGame(hero);
        else if (phase == Phase.WON) nextLevel();
        });
        bindKey("SPACE", "primarySpace", () -> { if (phase == Phase.TITLE) startGame(hero); });
        bindKey("1", "pickCat", () -> { if (phase == Phase.TITLE) startGame(Hero.CAT); });
        bindKey("2", "pickMouse", () -> { if (phase == Phase.TITLE) startGame(Hero.MOUSE); });
        bindKey("M", "music", () -> toggleMusic());

        // menu awal: klik gambar karakter = langsung main; arahkan mouse = sorot kartunya
        java.awt.event.MouseAdapter picker = new java.awt.event.MouseAdapter() {
            private Hero at(java.awt.Point pt) {
                if (board.catPick.contains(pt)) return Hero.CAT;
                if (board.mousePick.contains(pt)) return Hero.MOUSE;
                return null;
            }
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                if (phase != Phase.TITLE) return;
                Hero h = at(e.getPoint());
                if (h != null) startGame(h);
            }
            @Override public void mouseMoved(java.awt.event.MouseEvent e) {
                if (phase != Phase.TITLE) return;
                Hero h = at(e.getPoint());
                if (h != hover) { hover = h; if (h != null) hero = h; }
                board.setCursor(Cursor.getPredefinedCursor(h != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            }
            @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = null; }
        };
        board.addMouseListener(picker);
        board.addMouseMotionListener(picker);

        showTitleChrome(true);
        ticker.start();
        playMusic("music-game");   // backsound sudah jalan sejak layar judul
    }

    // ------------------------------------------------------------------
    //  Pilihan karakter
    // ------------------------------------------------------------------
    /** Di menu awal HUD dan tombol disembunyikan supaya layar pilih karakter bersih. */
    private void showTitleChrome(boolean title) {
        hud.setVisible(!title);
        footer.setVisible(!title);
        setBorder(title ? new EmptyBorder(0, 0, 0, 0) : new EmptyBorder(14, 14, 14, 14));
        board.setCursor(Cursor.getDefaultCursor());
        revalidate();
        repaint();
    }

    private void toTitle() {
        stopAdvance();
        phase = Phase.TITLE;
        game = new GameState(firstMaze, FINDER);
        level = 1;
        targetMoves = shortestFromStart(game);
        totalMs = budgetMs(game);
        board.reload();
        cards.show(controls, "title");
        showTitleChrome(true);
        playMusic("music-game");
    }

    // ------------------------------------------------------------------
    //  Tombol bergaya game
    // ------------------------------------------------------------------
    private static final class GameButton extends JButton {
        private final Color base;
        private final Shape arrow;   // != null berarti tombol arah (panah digambar, bukan teks)

        GameButton(String text, Color base) {
            this(text, base, null);
        }

        /** Tombol arah: panah digambar sebagai bentuk, jadi tidak bergantung pada font. */
        GameButton(int dr, int dc, Color base) {
            this("", base, arrowShape(dr, dc));
            setPreferredSize(new Dimension(60, 44));
            setToolTipText(dr < 0 ? "Atas" : dr > 0 ? "Bawah" : dc < 0 ? "Kiri" : "Kanan");
        }

        /** Panah menghadap kanan, lalu diputar sesuai arah (dr, dc). */
        private static Shape arrowShape(int dr, int dc) {
            Path2D p = new Path2D.Double();
            p.moveTo(12, 0);
            p.lineTo(0, -11);
            p.lineTo(0, -4.5);
            p.lineTo(-12, -4.5);
            p.lineTo(-12, 4.5);
            p.lineTo(0, 4.5);
            p.lineTo(0, 11);
            p.closePath();
            return AffineTransform.getRotateInstance(Math.atan2(dr, dc)).createTransformedShape(p);
        }

        private GameButton(String text, Color base, Shape arrow) {
            super(text);
            this.base = base;
            this.arrow = arrow;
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
            if (arrow != null) {
                Graphics2D a = (Graphics2D) g.create();
                a.translate(w / 2.0, off + (h - 6) / 2.0);
                a.translate(1, 2);
                a.setColor(new Color(0, 0, 0, 110));   // bayangan
                a.fill(arrow);
                a.translate(-1, -2);
                a.setColor(Color.WHITE);
                a.fill(arrow);
                a.dispose();
            } else {
                label(g, getText(), getFont(), Color.WHITE, w / 2.0, off + (h - 6) / 2.0, true);
            }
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
                if (phase == Phase.TITLE && dc != 0) {   // di menu awal: kiri = kucing, kanan = tikus
                    hero = dc < 0 ? Hero.CAT : Hero.MOUSE;
                    hover = null;
                    return;
                }
                if (phase != Phase.PLAYING) return;
                Cell before = game.player();
                boolean moved = game.move(dr, dc);
                if (moved) {
                    runMoves++;
                    board.puff(before, dr, dc);   // debu kartun di petak yang ditinggalkan
                    hint = null;
                    board.face(dc);
                    if (game.won()) win();
                    else { sfx.play("move"); draw("Terus cari pintu keluar!"); }
                } else {
                    board.bump(dr, dc);
                    sfx.play("bump");
                    long now = System.currentTimeMillis();
                    if (now - lastHitAt > 400) {          // tahan tombol tidak langsung menguras semua hati
                        lastHitAt = now;
                        if (--lives <= 0) { lives = 0; collapse(now); draw("Nyawa habis! Arena runtuh..."); return; }
                    }
                    draw("Aduh! Nabrak tembok, sisa " + lives + " hati.");
                }
            }
        };
        GameButton b = new GameButton(dr, dc, new Color(70, 90, 150));
        b.addActionListener(action);
        bar.add(b);
        for (String key : keys) getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        getActionMap().put(name, action);
    }

    // ------------------------------------------------------------------
    //  Alur permainan
    // ------------------------------------------------------------------
    private void startGame(Hero h) {
        stopAdvance();
        hero = h;
        hover = null;
        hintButton.setText(h == Hero.MOUSE ? "KEJU  -3s" : "HINT  -3s");
        showTitleChrome(false);
        level = 1;
        runMoves = 0;
        runHints = 0;
        game = new GameState(firstMaze, FINDER);
        beginLevel();
        playMusic("music-game");   // dari judul atau dari GAME OVER: ganti ke musik main
    }

    // ------------------------------------------------------------------
    //  Backsound
    // ------------------------------------------------------------------
    private void playMusic(String name) {
        if (overMusicDelay != null) overMusicDelay.stop();
        if (musicOn) sfx.loop(name);
    }

    private void toggleMusic() {
        musicOn = !musicOn;
        if (!musicOn) {
            if (overMusicDelay != null) overMusicDelay.stop();
            sfx.stopLoop();
            draw("Musik dimatikan (tekan M untuk menyalakan).");
        } else {
            if (phase == Phase.GAME_OVER) sfx.loop("music-over");
            else if (phase != Phase.FALLING) sfx.loop("music-game");
            draw("Musik dinyalakan.");
        }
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
        lives = MAX_LIVES; 
        lastHitAt = 0;
        targetMoves = shortestFromStart(game);
        panic = false;
        flashOn = false;
        fallDelay = null;
        fallSpin = null;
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
        sfx.play("restart");
        draw("Kembali ke start. Waktu tetap berjalan!");
    }

    private void win() {
    phase = Phase.WON;
    wonAt = System.currentTimeMillis();
    frozenLeft = Math.max(0, deadline - wonAt);
    hint = null; panic = false; flashOn = false;
    sfx.play("win");
    cards.show(controls, "won");
    draw("KELUAR dalam " + game.moves() + " langkah (terpendek " + targetMoves + "). Pilih LANJUT, KEMBALI, atau ULANG.");
    }

    private void nextLevel() { if (phase == Phase.WON) loadLevel(level + 1); }

    private void retryLevel() {   // maze yang sama, waktu dan hati mulai ulang
        stopAdvance();
        game = new GameState(game.maze(), FINDER);
        beginLevel();
    }

    private void stopAdvance() {
        if (advance != null) advance.stop();
    }

    private void showHint() {
        if (phase != Phase.PLAYING) return;
        long now = System.currentTimeMillis();
        if (hint != null) {
            draw(hero == Hero.MOUSE ? "Jejak keju masih ada, ikuti kejunya!" : "Hint masih menyala, ikuti jejak kaki kucing!");
            return;
        }
        if (deadline - now <= HINT_PENALTY_MS) {
            sfx.play("bump");
            draw("Sisa waktu kurang dari 3 detik. " + (hero == Hero.MOUSE ? "Keju" : "Hint") + " tidak bisa dipakai!");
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
        draw(hero == Hero.MOUSE ? "Jejak keju muncul 4,5 detik. Waktu dipotong 3 detik!"
                                 : "Hint menyala 4,5 detik. Waktu dipotong 3 detik!");
    }

    private void collapse(long now) {
        phase = Phase.FALLING;
        fallStart = now;
        hint = null;
        panic = false;
        flashOn = false;
        buildCollapse();
        sfx.stopLoop();            // musik berhenti, diganti gemuruh arena runtuh
        sfx.play("boom");
        draw("Waktu habis! Arena runtuh...");
    }

    private void gameOver() {
        phase = Phase.GAME_OVER;
        sfx.play("over");
        // musik GAME OVER mulai setelah jingle "over" selesai
        if (overMusicDelay != null) overMusicDelay.stop();
        overMusicDelay = new javax.swing.Timer(1000, e -> {
            if (phase == Phase.GAME_OVER && musicOn) sfx.loop("music-over");
        });
        overMusicDelay.setRepeats(false);
        overMusicDelay.start();
        cards.show(controls, "over");
        draw("Game over! Arena runtuh dan kamu jatuh.");
    }

    /** Dipanggil tiap 25 ms: menjalankan waktu, alarm, dan animasi. */
    private void tick() {
        long now = System.currentTimeMillis();
        board.step();
        if (phase == Phase.PLAYING) {
            if (hint != null && now >= hintUntil) hint = null;   // hint hilang sendiri
            long left = deadline - now;
            if (left <= 0) {
                collapse(now);
            } else {
                panic = left <= PANIC_SECONDS * 1000L;
                boolean on = panic && ((left / 250) % 2 == 1);   // kedip tiap 0,25 detik
                if (on && !flashOn) sfx.play(left <= 3000 ? "alarm" : "tick");
                flashOn = on;
            }
        } else if (phase == Phase.FALLING) {
            Cell p = game.player();
            if (!fallSfxDone && fallTime(now) >= tileDelay(p.row(), p.col()) + HERO_HANG) {
                fallSfxDone = true;
                sfx.play("fall");
            }
            if (now - fallStart >= FALL_MS) gameOver();
        }
        repaint();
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
        if (hero == Hero.MOUSE) {   // tema tikus: dapur malam yang hangat
            g.setPaint(new GradientPaint(0, 0, new Color(38, 26, 18), 0, getHeight(), new Color(64, 40, 24)));
        } else {
            g.setPaint(new GradientPaint(0, 0, new Color(50, 30, 40), 0, getHeight(), new Color(82, 46, 52)));   // ruang tamu malam
        }
        g.fillRect(0, 0, getWidth(), getHeight());
        if (panic) {   // seluruh jendela ikut berkedip merah
            g.setColor(flashOn ? new Color(200, 0, 0, 120) : new Color(120, 0, 0, 50));
            g.fillRect(0, 0, getWidth(), getHeight());
        }
        g.dispose();
    }

    // ------------------------------------------------------------------
    //  Persiapan arena runtuh
    // ------------------------------------------------------------------
    /**
     * Arena runtuh: tiap petak diberi waktu jatuh sendiri-sendiri.
     * Runtuhan menjalar dari pinggir arena ke dalam, dengan sedikit acak supaya tidak kaku.
     * Petak karakter selalu runtuh sekitar 0,7 detik, lalu karakternya ikut jatuh.
     */
    private void buildCollapse() {
        Maze m = game.maze();
        int h = m.height(), w = m.width();
        Random r = new Random();
        fallDelay = new double[h][w];
        fallSpin = new double[h][w];
        Cell p = game.player();
        for (int row = 0; row < h; row++) {
            for (int col = 0; col < w; col++) {
                int edge = Math.min(Math.min(row, h - 1 - row), Math.min(col, w - 1 - col));
                double wave = edge / (double) Math.max(1, Math.min(h, w) / 2);       // dari pinggir ke dalam
                fallDelay[row][col] = 0.35 + wave * 1.1 + r.nextDouble() * 0.35;
                fallSpin[row][col] = (r.nextDouble() - 0.5) * 2.4;
            }
        }
        fallDelay[p.row()][p.col()] = 0.7;   // lantai di bawah karakter
        fallSfxDone = false;
    }

    /** Detik sejak runtuh dimulai. */
    private double fallTime(long now) { return (now - fallStart) / 1000.0; }

    /** Waktu jatuh petak (r, c); karakter di atasnya jatuh sedikit setelahnya. */
    private double tileDelay(int r, int c) {
        return fallDelay == null ? Double.MAX_VALUE : fallDelay[r][c];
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

    private static final String[] HEART = {
    "..XX...XX..", ".XXXX.XXXX.", "XXXXXXXXXXX", "XXXXXXXXXXX", "XXXXXXXXXXX",
    ".XXXXXXXXX.", "..XXXXXXX..", "...XXXXX...", "....XXX....", ".....X....."};

/** Hati pixel-art: merah kalau masih ada, abu-abu kalau sudah hilang. */
private static void pixelHeart(Graphics2D g, double x, double y, double s, boolean full) {
    for (int pass = 0; pass < 2; pass++)
        for (int r = 0; r < HEART.length; r++)
            for (int c = 0; c < HEART[r].length(); c++) {
                if (HEART[r].charAt(c) != 'X') continue;
                double cx = x + c * s, cy = y + r * s;
                if (pass == 0) {
                    g.setColor(new Color(40, 10, 20));
                    g.fill(new Rectangle2D.Double(cx - s * 0.45, cy - s * 0.45, s * 1.9, s * 1.9));
                } else {
                    boolean hi = (r == 1 && c == 2) || (r == 2 && (c == 1 || c == 2));
                    g.setColor(full ? (hi ? new Color(255, 150, 160) : r >= 6 ? new Color(205, 30, 45) : new Color(235, 50, 60))
                                    : (hi ? new Color(170, 170, 178) : new Color(120, 120, 130)));
                    g.fill(new Rectangle2D.Double(cx, cy, s + 0.6, s + 0.6));
                }
            }
}

    private static void star(Graphics2D g, double cx, double cy, double r, boolean on) {
        Path2D p = new Path2D.Double();
        for (int k = 0; k < 10; k++) {
            double rr = k % 2 == 0 ? r : r * 0.48, a = -Math.PI / 2 + k * Math.PI / 5;
            double x = cx + Math.cos(a) * rr, y = cy + Math.sin(a) * rr;
            if (k == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.closePath();
        g.setColor(on ? new Color(255, 205, 40) : new Color(120, 92, 72));
        g.fill(p);
        g.setStroke(new BasicStroke((float) Math.max(2, r * 0.14), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(on ? new Color(140, 80, 10) : new Color(70, 48, 34));
        g.draw(p);
    }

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
            boolean boom = phase == Phase.FALLING || phase == Phase.GAME_OVER;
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

            for (int i = 0; i < MAX_LIVES; i++) pixelHeart(g, 146 + i * 30, 18, 2.2, i < lives);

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
            double rx = w - 100;
            // langkah / target terpendek; berubah oranye kalau sudah melebihi target (tetap boleh)
            Color stepColor = game.moves() > targetMoves ? new Color(255, 170, 90) : new Color(215, 220, 245);
            labelFit(g, "LANGKAH  " + game.moves() + " / " + targetMoves, 14f, stepColor, rx, 27, false, 160);
            label(g, (hero == Hero.MOUSE ? "KEJU  " : "HINT  ") + levelHints, sans(14f), new Color(255, 205, 100), rx, 54, false);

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
            puffs.clear();
            bumpCell = null;
            faceX = 1;
            snap();
            repaint();
        }

        void snap() {
            px = game.player().col() * T;
            py = game.player().row() * T;
        }

        /** Gerak halus karakter menuju petaknya. */
        void step() {
            double tx = game.player().col() * T, ty = game.player().row() * T;
            px += (tx - px) * 0.35;
            py += (ty - py) * 0.35;
            if (Math.abs(tx - px) < 0.5) px = tx;
            if (Math.abs(ty - py) < 0.5) py = ty;
        }

        void face(int dc) { if (dc != 0) faceX = dc; }

        // debu kartun: {x, y, waktu muncul, arah x, arah y}
        private final List<double[]> puffs = new ArrayList<>();

        void puff(Cell from, int dr, int dc) {
            long now = System.currentTimeMillis();
            for (int i = 0; i < 3; i++) {
                double side = (i - 1) * 7;
                puffs.add(new double[]{from.col() * T + T / 2.0 - dc * 8 + (dr != 0 ? side : 0),
                        from.row() * T + T * 0.72 - dr * 6 + (dc != 0 ? side * 0.5 : 0), now + i * 40, -dc, -dr});
            }
        }

        private void drawPuffs(Graphics2D g, long now) {
            puffs.removeIf(p -> now - p[2] > 500);
            for (double[] p : puffs) {
                double age = (now - p[2]) / 500.0;
                if (age < 0) continue;
                double r = 4 + age * 9;
                double x = p[0] + p[3] * age * 10, y = p[1] + p[4] * age * 10 - age * 6;
                g.setColor(new Color(235, 230, 220, al(170 * (1 - age))));
                g.fill(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
            }
        }

        /** Bintang berputar di atas kepala setelah menabrak tembok. */
        private void dizzyStars(Graphics2D g, double cx, double cy, double age) {
            double fade = Math.min(1, (0.8 - age) / 0.25);
            for (int i = 0; i < 3; i++) {
                double a = age * 9 + i * Math.PI * 2 / 3;
                double sx = cx + Math.cos(a) * 16, sy = cy + Math.sin(a) * 5;
                Path2D star = new Path2D.Double();
                for (int k = 0; k < 10; k++) {
                    double rr = k % 2 == 0 ? 5.5 : 2.4, ang = -Math.PI / 2 + k * Math.PI / 5;
                    double xx = sx + Math.cos(ang) * rr, yy = sy + Math.sin(ang) * rr;
                    if (k == 0) star.moveTo(xx, yy); else star.lineTo(xx, yy);
                }
                star.closePath();
                g.setColor(new Color(255, 214, 60, al(255 * fade)));
                g.fill(star);
                g.setColor(new Color(170, 110, 20, al(255 * fade)));
                g.setStroke(new BasicStroke(1f));
                g.draw(star);
            }
        }

        /** Gelembung "!" saat karakter sadar lantainya hilang. */
        private void shock(Graphics2D g, double cx, double cy) {
            g.setColor(Color.WHITE);
            g.fill(new RoundRectangle2D.Double(cx - 8, cy - 12, 16, 20, 8, 8));
            g.fillPolygon(new int[]{(int) cx - 4, (int) cx + 2, (int) cx - 8}, new int[]{(int) cy + 6, (int) cy + 6, (int) cy + 13}, 3);
            g.setColor(new Color(60, 40, 40));
            g.setStroke(new BasicStroke(1.5f));
            g.draw(new RoundRectangle2D.Double(cx - 8, cy - 12, 16, 20, 8, 8));
            label(g, "!", sans(16f), new Color(220, 40, 40), cx, cy - 2, false);
        }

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

            if (phase == Phase.TITLE) {   // menu awal punya tampilan sendiri, tanpa arena
                titleScreen(g, time);
                g.dispose();
                return;
            }

            // skala otomatis: papan di tengah, sisakan pinggiran untuk perabot di sekeliling arena
            double margin = Math.max(54, Math.min(getWidth(), getHeight()) * 0.14);
            double scale = Math.max(0.05, Math.min((getWidth() - 2 * margin) / mw, (getHeight() - 2 * margin) / mh));
            double offX = (getWidth() - mw * scale) / 2, offY = (getHeight() - mh * scale) / 2;
            surroundings(g, offX, offY, mw * scale, mh * scale, Math.min(offX, offY), time);

            // getaran: gemuruh saat arena runtuh, halus saat lampu merah menyala
            double shakeX = 0, shakeY = 0;
            if (phase == Phase.FALLING) {
                double et = fallTime(now);
                double k = et < 0.15 ? et / 0.15 : Math.max(0, 1 - (et - 0.15) / 1.8);
                double amp = 3.5 * k;
                shakeX = Math.sin(et * 55) * amp;
                shakeY = Math.cos(et * 43) * amp * 0.7;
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
            boolean mouseTheme = hero == Hero.MOUSE;
            // bingkai putih tebal seperti labirin di buku cerita, dengan bayangan lembut
            w.setColor(mouseTheme ? new Color(30, 80, 70, 60) : new Color(110, 50, 60, 60));
            w.fill(new RoundRectangle2D.Double(-10, -2, mw + 20, mh + 20, 22, 22));
            w.setColor(WALL_WHITE);
            w.fill(new RoundRectangle2D.Double(-10, -10, mw + 20, mh + 20, 22, 22));

            boolean falling = (phase == Phase.FALLING || phase == Phase.GAME_OVER) && fallDelay != null;
            double ft = falling ? fallTime(now) : -1;
            double bumpT = bumpAt < 0 ? 1 : (now - bumpAt) / 260.0;

            if (falling) {   // jurang gelap yang terlihat setelah lantai runtuh
                w.setPaint(new RadialGradientPaint(new Point2D.Double(mw / 2, mh / 2), (float) Math.hypot(mw, mh) / 2,
                        new float[]{0f, 1f}, new Color[]{new Color(4, 3, 8), new Color(22, 18, 30)}));
                w.fill(new Rectangle2D.Double(0, 0, mw, mh));

                // 1) petak yang sudah jatuh: yang jatuh duluan berada paling dalam, digambar paling dulu
                List<Cell> gone = new ArrayList<>();
                for (int r = 0; r < maze.height(); r++)
                    for (int c = 0; c < maze.width(); c++)
                        if (ft >= fallDelay[r][c]) gone.add(new Cell(r, c));
                gone.sort((p1, p2) -> Double.compare(fallDelay[p1.row()][p1.col()], fallDelay[p2.row()][p2.col()]));
                for (Cell p : gone) {
                    double f = ft - fallDelay[p.row()][p.col()];
                    Graphics2D t = (Graphics2D) w.create();
                    if (fallTransform(t, p.col() * T, p.row() * T, f, fallSpin[p.row()][p.col()])) {
                        drawTile(t, maze, p, 0, 0, time);
                        t.setColor(new Color(0, 0, 0, al(Math.min(230, f * 260))));   // makin gelap = makin dalam
                        t.fillRect(0, 0, T, T);
                    }
                    t.dispose();
                }

                // 2) karakter yang ikut jatuh
                Cell pl = game.player();
                double hf = ft - fallDelay[pl.row()][pl.col()] - HERO_HANG;
                if (hf >= 0) fallingSprite(w, px, py, hf, faceX * 3.0, time);
            }

            // 3) petak yang masih berdiri (retak dan bergetar sebelum jatuh)
            for (int r = 0; r < maze.height(); r++) {
                for (int c = 0; c < maze.width(); c++) {
                    Cell p = new Cell(r, c);
                    int x = c * T, y = r * T;
                    double q = 0;
                    if (falling) {
                        double d = fallDelay[r][c];
                        if (ft >= d) continue;
                        q = Math.max(0, Math.min(1, (ft - (d - 0.5)) / 0.5));   // retakan makin jelas
                    }
                    double tremble = q * Math.sin(ft * 70 + r * 3 + c * 5) * 1.8;
                    Graphics2D t = (Graphics2D) w.create();
                    t.translate(x + tremble, y + q * q * 2);
                    drawTile(t, maze, p, 0, 0, time);
                    if (q > 0) cracks(t, r, c, q);
                    if (!falling && bumpT < 1 && p.equals(bumpCell)) {   // tembok berkedip merah
                        t.setColor(new Color(255, 70, 70, al(150 * (1 - bumpT))));
                        t.fillRect(0, 0, T, T);
                    }
                    t.dispose();
                }
            }

            if (hint != null && phase == Phase.PLAYING) hintFx(w, hintPath, now);

            // panah penanda masuk dan keluar (memantul pelan)
            if (phase == Phase.PLAYING) {
                if (!game.player().equals(maze.start())) marker(w, maze.start(), time, new Color(110, 150, 220));
                marker(w, maze.exit(), time + 0.6, new Color(226, 88, 70));
            }

            // 4) karakter yang masih berdiri
            Cell pl = game.player();
            boolean heroDown = falling && ft >= fallDelay[pl.row()][pl.col()] + HERO_HANG;
            if (!falling) drawPuffs(w, now);
            if (!heroDown) {
                boolean hanging = falling && ft >= fallDelay[pl.row()][pl.col()];
                double jump = hanging ? Math.sin(Math.min(1, (ft - fallDelay[pl.row()][pl.col()]) / 0.2) * Math.PI / 2) * 10 : 0;
                heroSprite(w, px, py - jump, time, bumpT);              // melompat kaget sebelum jatuh
                if (hanging) shock(w, px + T / 2.0 + 16, py - jump - 4);
                double bumpAge = (now - bumpAt) / 1000.0;
                if (!falling && bumpAt >= 0 && bumpAge < 0.8) dizzyStars(w, px + T / 2.0, py + 4, bumpAge);
            }
        }

        /** Mengatur transform untuk benda yang jatuh ke jurang: mengecil, berputar, sedikit turun. */
        private boolean fallTransform(Graphics2D g, double x, double y, double f, double spin) {
            double s = 1 / (1 + f * f * 6.0);
            if (s < 0.04) return false;
            g.translate(x + T / 2.0, y + T / 2.0 + f * f * 50);
            g.rotate(spin * f);
            g.scale(s, s);
            g.translate(-T / 2.0, -T / 2.0);
            return true;
        }

        /** Karakter yang jatuh: pakai transform jatuh dan memudar. */
        private void fallingSprite(Graphics2D w, double x, double y, double f, double spin, double time) {
            Graphics2D t = (Graphics2D) w.create();
            if (fallTransform(t, x, y, f, spin)) {
                t.setComposite(AlphaComposite.SrcOver.derive((float) Math.max(0, 1 - f * 0.8)));
                heroSprite(t, 0, 0, time, 1);
            }
            t.dispose();
        }

        /** Satu petak di (x, y): tembok atau lantai, plus alas start dan pintu exit. */
        private void drawTile(Graphics2D g, Maze maze, Cell p, int x, int y, double time) {
            int r = p.row(), c = p.col();
            if (!maze.open(p)) {
                wall(g, x, y, r, c);
                return;
            }
            floor(g, x, y, r, c);
            if (p.equals(maze.start())) startPad(g, x, y);
            if (p.equals(maze.exit())) door(g, x, y, game.won(), time);
        }

        /** Retakan di petak (koordinat lokal 0..T), q = 0..1 seberapa parah. */
        private void cracks(Graphics2D g, int r, int c, double q) {
            Random rr = new Random(r * 131L + c * 17L);
            double sx = T * (0.3 + rr.nextDouble() * 0.4), sy = T * (0.3 + rr.nextDouble() * 0.4);
            g.setColor(new Color(20, 14, 12, al(220 * q)));
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int k = 0; k < 4; k++) {
                double a = rr.nextDouble() * Math.PI * 2, len = T * (0.25 + rr.nextDouble() * 0.35) * q;
                double mxk = sx + Math.cos(a) * len * 0.5 + (rr.nextDouble() - 0.5) * 6;
                double myk = sy + Math.sin(a) * len * 0.5 + (rr.nextDouble() - 0.5) * 6;
                g.draw(new Line2D.Double(sx, sy, mxk, myk));
                g.draw(new Line2D.Double(mxk, myk, sx + Math.cos(a) * len, sy + Math.sin(a) * len));
            }
        }

        private void heroSprite(Graphics2D g, double x, double y, double time, double bumpT) {
            if (hero == Hero.MOUSE) mouse(g, x, y, time, bumpT);
            else cat(g, x, y, time, bumpT);
        }

        // ==============================================================
        //  Arena gaya buku cerita: jalan pastel bertekstur kertas, tembok putih tipis
        //  (kucing = jalan merah muda, tikus = jalan hijau mint)
        // ==============================================================
        private void floor(Graphics2D g, int x, int y, int r, int c) {
            boolean m = hero == Hero.MOUSE;
            g.setColor(m ? new Color(166, 216, 198) : new Color(242, 166, 186));
            g.fillRect(x, y, T, T);
            Random rr = new Random(r * 7919L + c * 104729L);          // bintik tekstur kertas
            for (int i = 0; i < 7; i++) {
                double dx = rr.nextDouble() * T, dy = rr.nextDouble() * T, d = 1.5 + rr.nextDouble() * 2.2;
                g.setColor(rr.nextBoolean() ? new Color(255, 255, 255, 70)
                        : (m ? new Color(90, 150, 130, 45) : new Color(200, 100, 130, 45)));
                g.fill(new Ellipse2D.Double(x + dx, y + dy, d, d));
            }
        }

        private boolean isWall(Maze m, int r, int c) {
            if (r < 0 || c < 0 || r >= m.height() || c >= m.width()) return true;   // tepi papan ikut tersambung
            return !m.open(new Cell(r, c));
        }

        /** Tembok: dasar jalan + garis putih tebal yang tersambung ke tembok tetangganya. */
        private void wall(Graphics2D g, int x, int y, int r, int c) {
            floor(g, x, y, r, c);
            Maze m = game.maze();
            double tw = T * 0.58, cx = x + T / 2.0, cy = y + T / 2.0;
            Area bar = new Area(new RoundRectangle2D.Double(cx - tw / 2, cy - tw / 2, tw, tw, tw * 0.6, tw * 0.6));
            if (isWall(m, r - 1, c)) bar.add(new Area(new Rectangle2D.Double(cx - tw / 2, y, tw, T / 2.0)));
            if (isWall(m, r + 1, c)) bar.add(new Area(new Rectangle2D.Double(cx - tw / 2, cy, tw, T / 2.0)));
            if (isWall(m, r, c - 1)) bar.add(new Area(new Rectangle2D.Double(x, cy - tw / 2, T / 2.0, tw)));
            if (isWall(m, r, c + 1)) bar.add(new Area(new Rectangle2D.Double(cx, cy - tw / 2, T / 2.0, tw)));
            Graphics2D s2 = (Graphics2D) g.create();
            s2.clip(new Rectangle2D.Double(x, y, T, T));
            s2.translate(0, 3);
            s2.setColor(hero == Hero.MOUSE ? new Color(60, 120, 100, 70) : new Color(170, 80, 110, 70));
            s2.fill(bar);
            s2.dispose();
            g.setColor(WALL_WHITE);
            g.fill(bar);
        }

        /** Panah penanda di atas petak (masuk = biru, keluar = merah). */
        private void marker(Graphics2D g, Cell p, double time, Color col) {
            double bounce = Math.abs(Math.sin(time * 3)) * 6;
            double cx = p.col() * T + T / 2.0, top = p.row() * T - 4 - bounce;
            Path2D a = new Path2D.Double();
            a.moveTo(cx - 6, top - 22);
            a.lineTo(cx + 6, top - 22);
            a.lineTo(cx + 6, top - 10);
            a.lineTo(cx + 13, top - 10);
            a.lineTo(cx, top + 4);
            a.lineTo(cx - 13, top - 10);
            a.lineTo(cx - 6, top - 10);
            a.closePath();
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(a);
            g.setColor(col);
            g.fill(a);
            g.setStroke(new BasicStroke(1f));
        }

        // ==============================================================
        //  Sekeliling arena: lantai ruangan + perabot (pengganti pepohonan di peta)
        // ==============================================================
        private enum Decor { PLANT, LAMP, SOFA, ARMCHAIR, SHELF, TV, FRIDGE, STOVE, TABLE, CHEESE, SACK }

        private void surroundings(Graphics2D g, double bx, double by, double bw, double bh, double m, double time) {
            int W = getWidth(), H = getHeight();
            boolean mouseRoom = hero == Hero.MOUSE;
            Graphics2D f = (Graphics2D) g.create();
            f.clip(new RoundRectangle2D.Double(0, 0, W, H, 26, 26));
            if (mouseRoom) {                                          // lantai dapur: ubin besar
                int tile = Math.max(40, (int) (m * 0.75));
                for (int y = 0; y < H; y += tile)
                    for (int x = 0; x < W; x += tile) {
                        f.setColor(((x + y) / tile) % 2 == 0 ? new Color(238, 228, 206) : new Color(224, 210, 184));
                        f.fillRect(x, y, tile, tile);
                    }
            } else {                                                  // lantai ruang tamu: papan kayu
                int plank = Math.max(26, (int) (m * 0.38));
                for (int y = 0, row = 0; y < H; y += plank, row++) {
                    f.setColor(row % 2 == 0 ? new Color(204, 156, 106) : new Color(196, 148, 98));
                    f.fillRect(0, y, W, plank);
                    f.setColor(new Color(150, 104, 62, 120));
                    f.drawLine(0, y, W, y);
                    for (int x = (row % 3) * 70; x < W; x += 210) f.drawLine(x, y, x, y + plank);
                }
            }
            f.setPaint(new RadialGradientPaint(new Point2D.Double(W / 2.0, H / 2.0), (float) Math.hypot(W, H) * 0.6f,
                    new float[]{0.5f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(40, 20, 5, 90)}));
            f.fillRect(0, 0, W, H);

            double sz = Math.max(30, m * 0.78);
            Decor[] top = mouseRoom ? new Decor[]{Decor.FRIDGE, Decor.PLANT, Decor.STOVE, Decor.SACK, Decor.PLANT, Decor.TABLE}
                                    : new Decor[]{Decor.SOFA, Decor.PLANT, Decor.LAMP, Decor.SHELF, Decor.PLANT, Decor.ARMCHAIR};
            Decor[] bottom = mouseRoom ? new Decor[]{Decor.TABLE, Decor.CHEESE, Decor.PLANT, Decor.SACK, Decor.STOVE, Decor.PLANT}
                                       : new Decor[]{Decor.TV, Decor.PLANT, Decor.ARMCHAIR, Decor.LAMP, Decor.PLANT, Decor.SHELF};
            Decor[] side = mouseRoom ? new Decor[]{Decor.PLANT, Decor.CHEESE} : new Decor[]{Decor.PLANT, Decor.LAMP};

            // baris atas dan bawah
            int n = Math.max(1, (int) ((bw + sz * 0.4) / (sz * 1.35)));
            for (int i = 0; i < n; i++) {
                double x = bx + bw * (i + 0.5) / n;
                decor(f, top[i % top.length], x, by - m * 0.52, sz, time + i);
                decor(f, bottom[i % bottom.length], x, by + bh + m * 0.52, sz, time + i * 0.7);
            }
            // sisi kiri dan kanan
            int k = Math.max(1, (int) ((bh + sz * 0.4) / (sz * 1.3)));
            for (int i = 0; i < k; i++) {
                double y = by + bh * (i + 0.5) / k;
                decor(f, side[i % side.length], bx - m * 0.52, y, sz * 0.9, time + i);
                decor(f, side[(i + 1) % side.length], bx + bw + m * 0.52, y, sz * 0.9, time + i * 1.3);
            }
            // empat sudut: tanaman besar
            for (int i = 0; i < 4; i++)
                decor(f, Decor.PLANT, i % 2 == 0 ? bx - m * 0.52 : bx + bw + m * 0.52,
                        i < 2 ? by - m * 0.52 : by + bh + m * 0.52, sz, time + i * 2);
            f.dispose();
        }

        /** Satu perabot sederhana bergaya datar, digambar dalam kotak 60x60 lalu diskala ke ukuran sz. */
        private void decor(Graphics2D g0, Decor d, double cx, double cy, double sz, double time) {
            Graphics2D g = (Graphics2D) g0.create();
            g.translate(cx, cy);
            g.scale(sz / 60.0, sz / 60.0);
            g.setColor(new Color(60, 30, 10, 50));                    // bayangan di lantai
            g.fill(new Ellipse2D.Double(-24, 18, 48, 12));
            switch (d) {
                case PLANT -> {
                    g.setColor(new Color(204, 110, 80));
                    g.fillPolygon(new int[]{-11, 11, 8, -8}, new int[]{8, 8, 26, 26}, 4);
                    g.setColor(new Color(226, 136, 104));
                    g.fillRect(-13, 5, 26, 6);
                    double sway = Math.sin(time * 1.5) * 0.08;
                    Color[] leaf = {new Color(84, 160, 100), new Color(64, 140, 88), new Color(110, 182, 112)};
                    for (int i = 0; i < 5; i++) {
                        AffineTransform o = g.getTransform();
                        g.translate(0, 5);
                        g.rotate(-1.0 + i * 0.5 + sway);
                        g.setColor(leaf[i % 3]);
                        g.fill(new Ellipse2D.Double(-5, -26, 10, 26));
                        g.setTransform(o);
                    }
                }
                case LAMP -> {
                    g.setColor(new Color(255, 230, 150, al(70 + 30 * Math.sin(time * 2))));
                    g.fill(new Ellipse2D.Double(-22, -30, 44, 30));
                    g.setColor(new Color(90, 70, 60));
                    g.fill(new Ellipse2D.Double(-9, 20, 18, 6));
                    g.fillRect(-2, -10, 4, 32);
                    g.setColor(new Color(250, 214, 130));
                    g.fillPolygon(new int[]{-8, 8, 15, -15}, new int[]{-26, -26, -8, -8}, 4);
                }
                case SOFA, ARMCHAIR -> {
                    boolean sofa = d == Decor.SOFA;
                    double half = sofa ? 26 : 16;
                    Color body = sofa ? new Color(206, 92, 96) : new Color(70, 150, 160);
                    g.setColor(body.darker());
                    g.fill(new RoundRectangle2D.Double(-half, -16, half * 2, 20, 10, 10));      // sandaran
                    g.setColor(body);
                    g.fill(new RoundRectangle2D.Double(-half, -2, half * 2, 18, 8, 8));         // dudukan
                    g.setColor(body.darker());
                    g.fill(new RoundRectangle2D.Double(-half - 5, -8, 9, 26, 6, 6));            // lengan
                    g.fill(new RoundRectangle2D.Double(half - 4, -8, 9, 26, 6, 6));
                    g.setColor(new Color(255, 255, 255, 60));
                    if (sofa) g.drawLine(0, 0, 0, 14);
                    g.setColor(new Color(80, 50, 30));
                    g.fillRect((int) -half, 18, 4, 5);
                    g.fillRect((int) half - 4, 18, 4, 5);
                }
                case SHELF -> {
                    g.setColor(new Color(150, 98, 58));
                    g.fill(new RoundRectangle2D.Double(-18, -28, 36, 52, 4, 4));
                    g.setColor(new Color(116, 72, 40));
                    for (int i = 0; i < 3; i++) g.fillRect(-15, -26 + i * 16, 30, 13);
                    Color[] book = {new Color(220, 90, 80), new Color(80, 140, 210), new Color(240, 200, 80), new Color(100, 180, 120)};
                    for (int i = 0; i < 3; i++)
                        for (int j = 0; j < 5; j++)
                            if ((i + j) % 4 != 3) {
                                g.setColor(book[(i * 2 + j) % 4]);
                                g.fillRect(-14 + j * 6, -24 + i * 16, 5, 11);
                            }
                }
                case TV -> {
                    g.setColor(new Color(130, 84, 50));
                    g.fill(new RoundRectangle2D.Double(-24, 6, 48, 16, 4, 4));
                    g.setColor(new Color(50, 50, 60));
                    g.fill(new RoundRectangle2D.Double(-22, -24, 44, 30, 6, 6));
                    g.setColor(new Color(110, 170, 210));
                    g.fill(new RoundRectangle2D.Double(-19, -21, 38, 24, 4, 4));
                    g.setColor(new Color(255, 255, 255, 90));
                    g.fillPolygon(new int[]{-19, -6, -14, -19}, new int[]{-21, -21, 3, 3}, 4);
                }
                case FRIDGE -> {
                    g.setColor(new Color(214, 228, 236));
                    g.fill(new RoundRectangle2D.Double(-15, -30, 30, 54, 8, 8));
                    g.setColor(new Color(170, 186, 198));
                    g.drawLine(-15, -10, 15, -10);
                    g.fillRect(9, -24, 3, 9);
                    g.fillRect(9, -5, 3, 14);
                    g.setColor(new Color(240, 120, 110));                 // magnet lucu
                    g.fill(new Ellipse2D.Double(-9, -2, 6, 6));
                }
                case STOVE -> {
                    g.setColor(new Color(236, 236, 240));
                    g.fill(new RoundRectangle2D.Double(-20, -18, 40, 42, 6, 6));
                    g.setColor(new Color(60, 60, 70));
                    for (int i = 0; i < 4; i++) g.fill(new Ellipse2D.Double(-15 + (i % 2) * 18, -15 + (i / 2) * 11, 12, 8));
                    g.setColor(new Color(90, 90, 100));
                    g.fill(new RoundRectangle2D.Double(-14, 6, 28, 14, 4, 4));
                    g.setColor(new Color(255, 170, 90, al(90 + 60 * Math.sin(time * 3))));
                    g.fill(new RoundRectangle2D.Double(-11, 9, 22, 8, 3, 3));
                }
                case TABLE -> {
                    g.setColor(new Color(120, 76, 42));
                    g.fillRect(-16, 0, 4, 22);
                    g.fillRect(12, 0, 4, 22);
                    g.setColor(new Color(170, 112, 64));
                    g.fill(new Ellipse2D.Double(-24, -10, 48, 16));
                    g.setColor(new Color(240, 240, 245));                 // piring
                    g.fill(new Ellipse2D.Double(-8, -7, 16, 8));
                }
                case CHEESE -> {
                    g.translate(0, 4);
                    cheese(g, 1.7, 1);
                }
                case SACK -> {
                    g.setColor(new Color(226, 206, 160));
                    g.fill(new RoundRectangle2D.Double(-16, -18, 32, 42, 18, 18));
                    g.setColor(new Color(170, 140, 90));
                    g.fill(new Ellipse2D.Double(-6, -24, 12, 8));
                    g.setColor(new Color(150, 120, 80));
                    g.fill(new Ellipse2D.Double(-8, -2, 16, 10));
                }
            }
            g.dispose();
        }

        /** Alas start versi ruang tamu: keset bertulisan. */
        private void startPad(Graphics2D g, int x, int y) {
            if (hero == Hero.MOUSE) { rug(g, x, y); return; }
            g.setColor(new Color(196, 150, 84));
            g.fill(new RoundRectangle2D.Double(x + 6, y + 14, T - 12, T - 28, 8, 8));
            g.setColor(new Color(150, 104, 50));
            g.setStroke(new BasicStroke(2f));
            g.draw(new RoundRectangle2D.Double(x + 9, y + 17, T - 18, T - 34, 6, 6));
            g.setStroke(new BasicStroke(1f));
            label(g, "START", sans(9f), new Color(120, 76, 34), x + T / 2.0, y + T / 2.0, false);
        }

        /** Pintu exit: bercahaya hijau supaya mudah dicari, terbuka terang saat menang. */
        private void door(Graphics2D g, int x, int y, boolean open, double time) {
            if (hero == Hero.MOUSE) { mouseHole(g, x, y, open, time); return; }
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
            if (hero == Hero.MOUSE) { cheeseTrail(g, path, now); return; }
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

        // ==============================================================
        //  Tema TIKUS: dapur (lantai kayu, tembok batu, lubang tikus, jejak keju)
        // ==============================================================
        /** Alas start versi dapur: keset bulat merah-putih. */
        private void rug(Graphics2D g, int x, int y) {
            g.setColor(new Color(200, 66, 66));
            g.fill(new Ellipse2D.Double(x + 6, y + 12, T - 12, T - 24));
            g.setColor(new Color(250, 236, 220));
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{4f, 4f}, 0f));
            g.draw(new Ellipse2D.Double(x + 10, y + 16, T - 20, T - 32));
            g.setStroke(new BasicStroke(1f));
        }

        /** Exit versi tikus: lubang tikus di plint lemari, bercahaya. */
        private void mouseHole(Graphics2D g, int x, int y, boolean open, double time) {
            Color glow = open ? new Color(255, 230, 120, al(100 + 60 * Math.sin(time * 6)))
                              : new Color(255, 200, 90, al(60 + 40 * Math.sin(time * 3)));
            g.setColor(glow);
            g.fillOval(x - 4, y - 4, T + 8, T + 8);
            g.setColor(new Color(150, 96, 56));                    // potongan dinding kayu
            g.fill(new RoundRectangle2D.Double(x + 4, y + 6, T - 8, T - 8, 10, 10));
            g.setColor(new Color(196, 196, 204));
            g.fill(new RoundRectangle2D.Double(x + 4, y + 6, T - 8, 7, 6, 6));
            Path2D hole = new Path2D.Double();                    // lengkungan lubang
            hole.moveTo(x + 15, y + T - 2);
            hole.lineTo(x + 15, y + 32);
            hole.curveTo(x + 15, y + 17, x + T - 15, y + 17, x + T - 15, y + 32);
            hole.lineTo(x + T - 15, y + T - 2);
            hole.closePath();
            g.setColor(open ? new Color(255, 236, 160) : new Color(30, 18, 12));
            g.fill(hole);
            g.setColor(new Color(110, 68, 36));
            g.setStroke(new BasicStroke(2f));
            g.draw(hole);
            g.setStroke(new BasicStroke(1f));
        }

        /** Hint versi tikus: potongan keju di sepanjang rute terpendek, muncul berurutan. */
        private void cheeseTrail(Graphics2D g, List<Cell> path, long now) {
            long age = now - hintStart, remain = hintUntil - now;
            double fade = Math.max(0, Math.min(1, Math.min(age / 250.0, remain / 500.0)));
            for (int i = 1; i < path.size(); i++) {
                Cell b = path.get(i);
                double pop = Math.max(0, Math.min(1, (age - i * 40) / 200.0));
                if (pop <= 0) continue;
                AffineTransform old = g.getTransform();
                g.translate(b.col() * T + T / 2.0, b.row() * T + T / 2.0 + Math.sin(now / 180.0 + i) * 1.5);
                g.scale(pop, pop);
                cheese(g, 1.0, fade);
                g.setTransform(old);
            }
        }

        /** Potongan keju segitiga dengan lubang, digambar di sekitar (0, 0). */
        private void cheese(Graphics2D g, double size, double alpha) {
            AffineTransform old = g.getTransform();
            g.scale(size, size);
            Path2D w = new Path2D.Double();
            w.moveTo(-13, 8);
            w.lineTo(13, 8);
            w.lineTo(13, -4);
            w.lineTo(-13, -10);
            w.closePath();
            g.setColor(new Color(0, 0, 0, al(60 * alpha)));
            g.translate(1.5, 2);
            g.fill(w);
            g.translate(-1.5, -2);
            g.setColor(new Color(255, 206, 60, al(245 * alpha)));
            g.fill(w);
            g.setColor(new Color(255, 230, 130, al(245 * alpha)));   // sisi atas lebih terang
            Path2D top = new Path2D.Double();
            top.moveTo(-13, -10);
            top.lineTo(13, -4);
            top.lineTo(13, -1);
            top.lineTo(-13, -7);
            top.closePath();
            g.fill(top);
            g.setColor(new Color(214, 150, 30, al(245 * alpha)));
            g.fill(new Ellipse2D.Double(-8, -2, 6, 5));
            g.fill(new Ellipse2D.Double(3, 1, 5, 4));
            g.fill(new Ellipse2D.Double(-1, -5, 3.5, 3));
            g.setColor(new Color(190, 130, 20, al(245 * alpha)));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(w);
            g.setTransform(old);
        }

        /** Karakter tikus abu-abu (tampak samping), menghadap faceX. */
        private void mouse(Graphics2D g, double x, double y, double time, double bumpT) {
            double bob = Math.sin(time * 7) * 1.5;
            double moving = Math.abs(game.player().col() * T - px) + Math.abs(game.player().row() * T - py);
            if (moving > 1) bob = -Math.abs(Math.sin(time * 22)) * 4;
            double recoilX = 0, recoilY = 0;
            if (bumpT < 1) {
                double o = Math.sin(Math.PI * bumpT) * 10;
                recoilX = bumpDc * o;
                recoilY = bumpDr * o;
            }
            double cx = x + T / 2.0 + recoilX, cy = y + T / 2.0 + 4 + bob + recoilY;
            AffineTransform old = g.getTransform();
            g.translate(cx, cy);
            g.scale(faceX, 1);                                    // balik arah sesuai hadap
            Color fur = new Color(158, 158, 170), dark = new Color(118, 118, 132), pink = new Color(240, 150, 170);

            g.setColor(new Color(0, 0, 0, 50));                   // bayangan
            g.fill(new Ellipse2D.Double(-15, 10, 30, 7));
            g.setColor(pink);                                     // ekor
            g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D tail = new Path2D.Double();
            tail.moveTo(-12, 6);
            tail.curveTo(-24, 8, -22, -8, -28 + Math.sin(time * 5) * 2, -10);
            g.draw(tail);
            g.setColor(fur);                                      // badan
            g.fill(new Ellipse2D.Double(-15, -6, 26, 18));
            g.setColor(dark);                                     // kaki
            g.fill(new Ellipse2D.Double(-10, 8, 7, 5));
            g.fill(new Ellipse2D.Double(2, 8, 7, 5));
            g.setColor(fur);                                      // kepala + moncong
            g.fill(new Ellipse2D.Double(1, -13, 18, 16));
            g.fillPolygon(new int[]{14, 24, 14}, new int[]{-9, -2, 2}, 3);
            g.setColor(dark);                                     // telinga
            g.fill(new Ellipse2D.Double(-1, -24, 14, 14));
            g.setColor(pink);
            g.fill(new Ellipse2D.Double(2, -21, 8, 8));
            g.fill(new Ellipse2D.Double(21, -5, 5, 5));            // hidung
            g.setColor(Color.BLACK);                              // mata
            g.fill(new Ellipse2D.Double(11, -9, 4.5, 4.5));
            g.setColor(Color.WHITE);
            g.fill(new Ellipse2D.Double(12.5, -8.5, 1.6, 1.6));
            g.setColor(new Color(60, 60, 70, 170));               // kumis
            g.setStroke(new BasicStroke(0.9f));
            g.draw(new Line2D.Double(18, -2, 30, -6));
            g.draw(new Line2D.Double(18, -1, 30, 1));
            g.setTransform(old);
        }

        /** Lapisan layar penuh: lampu merah, judul + pilih karakter, game over. */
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
                g.setColor(new Color(20, 12, 6, 150));
                g.fillRect(0, 0, W, H);
                double pw = Math.min(W * 0.5, 360), ph = Math.min(H * 0.8, 420), x0 = (W - pw) / 2, y0 = (H - ph) / 2;
                RoundRectangle2D panel = new RoundRectangle2D.Double(x0, y0, pw, ph, 34, 34);
                g.setColor(new Color(0, 0, 0, 110));
                g.fill(new RoundRectangle2D.Double(x0 + 6, y0 + 10, pw, ph, 34, 34));
                g.setPaint(new GradientPaint(0, (float) y0, new Color(150, 108, 76), 0, (float) (y0 + ph), new Color(102, 70, 48)));
                g.fill(panel);
                Graphics2D rays = (Graphics2D) g.create();            // sinar di belakang bintang
                rays.clip(panel);
                rays.setColor(new Color(255, 230, 170, 22));
                double rcy = y0 + ph * 0.34;
                for (int i = 0; i < 12; i++) {
                    double a = time * 0.3 + i * Math.PI / 6;
                    Path2D t = new Path2D.Double();
                    t.moveTo(W / 2.0, rcy);
                    t.lineTo(W / 2.0 + Math.cos(a) * pw, rcy + Math.sin(a) * pw);
                    t.lineTo(W / 2.0 + Math.cos(a + 0.2) * pw, rcy + Math.sin(a + 0.2) * pw);
                    t.closePath();
                    rays.fill(t);
                }
                rays.dispose();
                g.setStroke(new BasicStroke(5f));
                g.setColor(new Color(70, 44, 28));
                g.draw(panel);

                label(g, "COMPLETE", display((float) (pw * 0.12)), Color.WHITE, W / 2.0, y0 + ph * 0.11, true);
                int got = Math.max(1, lives);                         // bintang = sisa hati (minimal 1)
                double[] sx = {-0.22, 0, 0.22}, sr = {0.12, 0.17, 0.12}, sy = {0.05, 0, 0.05};
                for (int i = 0; i < 3; i++) {
                    double pop = Math.min(1, Math.max(0, (now - wonAt - i * 250L) / 250.0));   // muncul bergantian
                    if (pop > 0) star(g, W / 2.0 + sx[i] * pw, rcy + sy[i] * ph, pw * sr[i] * pop, i < got);
                }
                double lw = pw * 0.62, lh = ph * 0.12, ly = y0 + ph * 0.56;
                g.setColor(new Color(90, 62, 42, 200));
                g.fill(new RoundRectangle2D.Double((W - lw) / 2, ly, lw, lh, 20, 20));
                label(g, "LEVEL " + level, display((float) (lh * 0.55)), new Color(255, 236, 200), W / 2.0, ly + lh / 2, false);
                labelFit(g, "LANGKAH  " + game.moves() + " / " + targetMoves, (float) (ph * 0.05), new Color(255, 214, 90),
                W / 2.0, y0 + ph * 0.80, true, pw * 0.85);
                labelFit(g, "SISA WAKTU  " + clock(frozenLeft), (float) (ph * 0.05), new Color(235, 255, 240),
                W / 2.0, y0 + ph * 0.89, true, pw * 0.85);
            }

            if (phase == Phase.FALLING || phase == Phase.GAME_OVER) {
                double et = (now - fallStart) / 1000.0;   // layar meredup pelan setelah semuanya jatuh
                double dark = phase == Phase.GAME_OVER ? 1 : Math.max(0, Math.min(1, (et - 2.0) / 1.0));
                g.setColor(new Color(0, 0, 0, al(190 * dark)));
                g.fillRect(0, 0, W, H);
            }

            if (phase == Phase.GAME_OVER) {
                float big = Math.min(W / 7f, H / 4.5f);
                title(g, "GAME OVER", big, W / 2.0, H * 0.32, W * 0.85);
                String who = hero == Hero.MOUSE ? "Si tikus" : "Si kucing";
                labelFit(g, "Arena runtuh! " + who + " jatuh ke jurang.", Math.max(14f, big * 0.3f),
                        new Color(255, 225, 220), W / 2.0, H * 0.48, true, W * 0.92);
                labelFit(g, "Sampai level " + level + "   |   " + runMoves + " langkah   |   " + runHints
                        + (hero == Hero.MOUSE ? " keju" : " hint"),
                        Math.max(13f, big * 0.26f), new Color(200, 205, 230), W / 2.0, H * 0.58, true, W * 0.92);
                label(g, "Mau coba lagi?", sans(big * 0.5f),
                        new Color(255, 214, 90, al(190 + 65 * Math.sin(time * 4))), W / 2.0, H * 0.76, true);
            }

        }

        // ==============================================================
        //  Menu awal: pilih karakter (klik gambar = langsung main)
        // ==============================================================
        final Rectangle2D catPick = new Rectangle2D.Double(), mousePick = new Rectangle2D.Double();
        private double liftCat, liftMouse;   // animasi kartu naik saat disorot

        private void titleScreen(Graphics2D g, double time) {
            int W = getWidth(), H = getHeight();

            // latar: dinding ruang tamu kartun (wallpaper bergaris + lampu hangat + lantai kayu)
            g.setColor(new Color(240, 224, 194));
            g.fillRect(0, 0, W, H);
            int stripe = Math.max(36, W / 30);
            for (int sx = 0; sx < W + stripe; sx += stripe) {
                g.setColor(new Color(186, 204, 166));
                g.fillRect(sx, 0, stripe / 3, H);
                g.setColor(new Color(214, 120, 110, 150));
                for (int fy = (sx / stripe) % 2 * 40 + 20; fy < H; fy += 80)
                    g.fill(new Ellipse2D.Double(sx + stripe * 0.66 - 3, fy, 6, 6));
            }
            double floorY = H * 0.86;
            g.setColor(new Color(196, 160, 120));                         // list atas
            g.fillRect(0, 0, W, Math.max(8, H / 60));
            g.setColor(new Color(132, 82, 46));                           // plint
            g.fillRect(0, (int) floorY - Math.max(10, H / 45), W, Math.max(10, H / 45));
            g.setPaint(new GradientPaint(0, (float) floorY, new Color(168, 112, 66), 0, H, new Color(122, 78, 44)));
            g.fillRect(0, (int) floorY, W, H - (int) floorY);             // lantai kayu
            g.setColor(new Color(100, 62, 34, 120));
            int plank = Math.max(80, W / 9);
            for (int px0 = 0; px0 < W; px0 += plank) g.drawLine(px0, (int) floorY, px0 - 30, H);
            // cahaya lampu dari atas yang sedikit berdenyut
            float glow = (float) (0.85 + 0.15 * Math.sin(time * 1.3));
            g.setPaint(new RadialGradientPaint(new Point2D.Float(W / 2f, -H * 0.1f), H * 0.95f * glow,
                    new float[]{0f, 1f}, new Color[]{new Color(255, 236, 170, 110), new Color(255, 236, 170, 0)}));
            g.fillRect(0, 0, W, H);
            g.setPaint(new RadialGradientPaint(new Point2D.Float(W / 2f, H * 0.5f), (float) Math.hypot(W, H) * 0.65f,
                    new float[]{0.55f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(60, 30, 10, 110)}));
            g.fillRect(0, 0, W, H);

            // judul
            float big = (float) Math.min(W / 8.0, H * 0.115);
            title(g, "MAZE ESCAPE", big, W / 2.0, H * 0.15, W * 0.8);
            float sub = Math.max(13f, big * 0.24f);
            String subText = "Pilih karakter untuk mulai";
            Font sf = sans(sub);
            double tw = g.getFontMetrics(sf).stringWidth(subText);
            double sy = H * 0.15 + big * 0.62;
            label(g, subText, sf, new Color(96, 58, 32), W / 2.0, sy, false);
            g.setStroke(new BasicStroke(2f));
            g.setColor(new Color(96, 58, 32, 130));
            double lineW = Math.min(90, W * 0.08);
            g.draw(new Line2D.Double(W / 2.0 - tw / 2 - 16 - lineW, sy, W / 2.0 - tw / 2 - 16, sy));
            g.draw(new Line2D.Double(W / 2.0 + tw / 2 + 16, sy, W / 2.0 + tw / 2 + 16 + lineW, sy));

            // dua kartu karakter
            double cw = Math.min(W * 0.27, H * 0.40), ch = cw * 1.32;
            double gap = cw * 0.2, top = Math.max(sy + sub * 1.2 + ch * 0.1, H * 0.54 - ch / 2);
            catPick.setRect(W / 2.0 - gap / 2 - cw, top, cw, ch);
            mousePick.setRect(W / 2.0 + gap / 2, top, cw, ch);
            liftCat += ((hero == Hero.CAT ? 1 : 0) - liftCat) * 0.2;
            liftMouse += ((hero == Hero.MOUSE ? 1 : 0) - liftMouse) * 0.2;
            heroCard(g, catPick, Hero.CAT, liftCat, time);
            heroCard(g, mousePick, Hero.MOUSE, liftMouse, time);

            // petunjuk kecil di bawah
            labelFit(g, "Klik karakter untuk main   |   Kiri / Kanan pilih, Enter mulai   |   M musik",
                    Math.max(11f, big * 0.17f), new Color(255, 236, 205),
                    W / 2.0, (floorY + H) / 2, true, W * 0.9);
        }

        /** Satu kartu karakter: panggung bertema, karakter, nama, keterangan hint, dan tombol "main". */
        private void heroCard(Graphics2D g0, Rectangle2D box, Hero h, double lift, double time) {
            Graphics2D g = (Graphics2D) g0.create();
            boolean mouseCard = h == Hero.MOUSE;
            double x = box.getX(), y = box.getY() - lift * 12, w = box.getWidth(), hh = box.getHeight();
            double s = 1 + lift * 0.04;
            g.translate(x + w / 2, y + hh / 2);
            g.scale(s, s);
            g.translate(-w / 2, -hh / 2);

            Color accent = mouseCard ? new Color(255, 200, 70) : new Color(255, 150, 70);
            // cahaya di belakang kartu yang terpilih
            if (lift > 0.02) {
                g.setPaint(new RadialGradientPaint(new Point2D.Double(w / 2, hh / 2), (float) (w * 0.95),
                        new float[]{0f, 1f}, new Color[]{new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), al(90 * lift)),
                                                       new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 0)}));
                g.fill(new Ellipse2D.Double(-w * 0.45, -hh * 0.35, w * 1.9, hh * 1.7));
            }
            RoundRectangle2D card = new RoundRectangle2D.Double(0, 0, w, hh, 30, 30);
            // digantung seperti pigura: paku + tali
            double sway = Math.sin(time * 1.6 + (mouseCard ? 1.5 : 0)) * (1 - lift) * 0.8;
            g.setStroke(new BasicStroke(2f));
            g.setColor(new Color(110, 70, 40));
            g.draw(new Line2D.Double(w / 2, -hh * 0.07, w * 0.22, 2));
            g.draw(new Line2D.Double(w / 2, -hh * 0.07, w * 0.78, 2));
            g.setColor(new Color(90, 90, 96));
            g.fill(new Ellipse2D.Double(w / 2 - 5, -hh * 0.07 - 5, 10, 10));
            g.rotate(Math.toRadians(sway), w / 2, -hh * 0.07);
            g.setColor(new Color(60, 30, 10, 80));
            g.fill(new RoundRectangle2D.Double(6, 12, w, hh, 30, 30));
            g.setColor(new Color(150, 96, 52));                          // bingkai kayu
            g.fill(new RoundRectangle2D.Double(-7, -7, w + 14, hh + 14, 36, 36));
            g.setColor(new Color(186, 130, 76));
            g.setStroke(new BasicStroke(2f));
            g.draw(new RoundRectangle2D.Double(-4, -4, w + 8, hh + 8, 33, 33));
            g.setPaint(mouseCard ? new GradientPaint(0, 0, new Color(92, 62, 40), 0, (float) hh, new Color(52, 34, 22))
                                 : new GradientPaint(0, 0, new Color(70, 92, 140), 0, (float) hh, new Color(40, 52, 88)));
            g.fill(card);

            // panggung: lantai tema karakter + karakter + jejak hint
            double pad = w * 0.07, stW = w - 2 * pad, stH = hh * 0.56;
            RoundRectangle2D stage = new RoundRectangle2D.Double(pad, pad, stW, stH, 20, 20);
            Shape oldClip = g.getClip();
            g.clip(stage);
            Hero saved = hero;
            hero = h;                                   // pakai tema karakter ini untuk lantai
            double k = stH / (T * 2.0);
            AffineTransform ot = g.getTransform();
            g.translate(pad, pad);
            g.scale(k, k);
            for (int r = 0; r < 3; r++)
                for (int c = 0; c < (int) Math.ceil(stW / (T * k)) + 1; c++) floor(g, c * T, r * T, r, c);
            g.setTransform(ot);
            g.setPaint(new RadialGradientPaint(new Point2D.Double(pad + stW / 2, pad + stH * 0.55), (float) (stW * 0.75),
                    new float[]{0.35f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(0, 0, 0, 140)}));
            g.fill(stage);
            // jejak hint di lantai (pratinjau)
            for (int i = 0; i < 3; i++) {
                AffineTransform o2 = g.getTransform();
                g.translate(pad + stW * (0.2 + i * 0.3), pad + stH * 0.86);
                g.scale(k * 0.75, k * 0.75);
                if (mouseCard) cheese(g, 0.9, 0.9);
                else {
                    g.setColor(new Color(150, 85, 50, 210));
                    g.fill(new Ellipse2D.Double(-10, -7, 15, 14));
                    for (double[] t : new double[][]{{8, -8}, {12, -3}, {12, 3}, {8, 8}})
                        g.fill(new Ellipse2D.Double(t[0] - 3.2, t[1] - 3.2, 6.4, 6.4));
                }
                g.setTransform(o2);
            }
            // karakter
            AffineTransform o3 = g.getTransform();
            double ck = stH / (T * 1.25);
            g.translate(pad + stW / 2, pad + stH * 0.47 + (lift > 0.5 ? -Math.abs(Math.sin(time * 4)) * 4 : 0));
            g.scale(ck, ck);
            heroSprite(g, -T / 2.0, -T / 2.0, time, 1);
            g.setTransform(o3);
            hero = saved;
            g.setClip(oldClip);
            g.setStroke(new BasicStroke(1.5f));
            g.setColor(new Color(255, 255, 255, 40));
            g.draw(stage);

            // nama + keterangan
            double ty = pad + stH;
            label(g, h.label, display((float) (w * 0.13)), lift > 0.5 ? accent : new Color(235, 230, 250),
                    w / 2, ty + hh * 0.1, true);
            label(g, mouseCard ? "Hint: jejak keju" : "Hint: jejak kaki", sans((float) Math.max(11, w * 0.06)),
                    new Color(220, 210, 240, 200), w / 2, ty + hh * 0.18, false);

            // tombol "main" berbentuk pil
            double pw = w * 0.62, ph = hh * 0.095, px0 = (w - pw) / 2, py0 = hh - pad - ph;
            RoundRectangle2D pill = new RoundRectangle2D.Double(px0, py0, pw, ph, ph, ph);
            if (lift > 0.5) {
                g.setPaint(new GradientPaint(0, (float) py0, accent.brighter(), 0, (float) (py0 + ph), accent.darker()));
                g.fill(pill);
                Font pf = sans((float) (ph * 0.5));
                double txw = g.getFontMetrics(pf).stringWidth("MAIN"), tri = ph * 0.32;
                double cx0 = w / 2 - (txw + tri * 1.6) / 2;
                label(g, "MAIN", pf, new Color(60, 30, 5), cx0 + txw / 2, py0 + ph / 2, false);
                Path2D play = new Path2D.Double();                 // segitiga "play" digambar, bukan karakter font
                double tx = cx0 + txw + tri * 0.6, tyc = py0 + ph / 2;
                play.moveTo(tx, tyc - tri / 2);
                play.lineTo(tx + tri, tyc);
                play.lineTo(tx, tyc + tri / 2);
                play.closePath();
                g.setColor(new Color(60, 30, 5));
                g.fill(play);
            } else {
                g.setStroke(new BasicStroke(1.5f));
                g.setColor(new Color(255, 255, 255, 90));
                g.draw(pill);
                label(g, "MAIN", sans((float) (ph * 0.5)), new Color(235, 230, 250, 200), w / 2, py0 + ph / 2, false);
            }

            // bingkai kartu
            g.setStroke(new BasicStroke(lift > 0.5 ? 3.5f : 1.5f));
            g.setColor(lift > 0.5 ? accent : new Color(255, 255, 255, 50));
            g.draw(card);
            g.dispose();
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
                        ? AudioSystem.getAudioInputStream(java.net.URI.create(source).toURL())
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

        // ---- backsound: satu musik berulang dalam satu waktu ----
        private volatile int loopGen;     // naik setiap kali musik diganti/dihentikan
        private volatile String looping;  // nama musik yang sedang diputar

        /** Memutar musik berulang-ulang sampai stopLoop() atau loop() dengan musik lain. */
        void loop(String name) {
            if (name.equals(looping)) return;
            stopLoop();
            byte[] d = data.get(name);
            AudioFormat f = formats.get(name);
            if (d == null || f == null) return;
            final int my = ++loopGen;
            looping = name;
            Thread t = new Thread(() -> {
                int frame = f.getFrameSize();
                int chunk = Math.max(frame, (int) (f.getFrameRate() * 0.05) * frame);   // potongan 50 ms
                int len = d.length - d.length % frame;
                try (SourceDataLine line = AudioSystem.getSourceDataLine(f)) {
                    line.open(f, chunk * 6);   // buffer kecil supaya musik cepat berhenti saat diganti
                    line.start();
                    int pos = 0;
                    while (loopGen == my && len > 0) {
                        int n = Math.min(chunk, len - pos);
                        line.write(d, pos, n);
                        pos += n;
                        if (pos >= len) pos = 0;
                    }
                    line.stop();
                    line.flush();
                } catch (Exception ex) {
                    if (!warned) {
                        warned = true;
                        System.err.println("[Audio] Gagal memutar musik: " + ex);
                    }
                }
            }, "music-" + name);
            t.setDaemon(true);
            t.start();
        }

        void stopLoop() {
            loopGen++;
            looping = null;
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

        // ---- Musik bawaan (dibuat lewat kode, tidak perlu file) ----
        private static final int SR = 22050;

        private static double hz(int midi) { return 440.0 * Math.pow(2, (midi - 69) / 12.0); }

        /** Mengubah buffer double (-1..1) jadi PCM 16-bit. */
        private static byte[] pcm(double[] buf, double gain) {
            byte[] out = new byte[buf.length * 2];
            for (int i = 0; i < buf.length; i++) put(out, i, buf[i] * gain);
            return out;
        }

        /** Menambahkan satu nada ke buffer. wave: 0 = sinus lembut, 1 = segitiga. */
        private static void note(double[] buf, double start, double dur, double freq, double vol,
                                 int wave, double attack, double decay) {
            int s = (int) (start * SR), n = (int) (dur * SR);
            double ph = 0, step = 2 * Math.PI * freq / SR;
            for (int i = 0; i < n && s + i < buf.length; i++) {
                double t = (double) i / SR;
                double env = Math.min(1, t / attack) * Math.exp(-t * decay);
                double rel = Math.min(1, (n - i) / (SR * 0.03));            // ujung nada tidak "klik"
                double x = wave == 1 ? (2 / Math.PI) * Math.asin(Math.sin(ph))
                                     : Math.sin(ph) + 0.25 * Math.sin(2 * ph);
                buf[s + i] += x * vol * env * rel;
                ph += step;
            }
        }

        /** Nada "kotak" lembut (harmonik ganjil) untuk melodi utama. */
        private static void lead(double[] buf, double start, double dur, double freq, double vol) {
            int st = (int) (start * SR), n = (int) (dur * SR);
            double ph = 0, step = 2 * Math.PI * freq / SR;
            for (int i = 0; i < n && st + i < buf.length; i++) {
                double t = (double) i / SR;
                double env = Math.min(1, t / 0.008) * (0.55 + 0.45 * Math.exp(-t * 5));
                double rel = Math.min(1, (n - i) / (SR * 0.025));
                double vib = t > 0.15 ? Math.sin(t * 2 * Math.PI * 5.5) * 0.004 : 0;   // vibrato kecil
                double x = Math.sin(ph) + Math.sin(3 * ph) / 3 * 0.6 + Math.sin(5 * ph) / 5 * 0.3;
                buf[st + i] += x * vol * env * rel;
                ph += step * (1 + vib);
            }
        }

        /** Kick drum: sinus yang nadanya turun cepat. */
        private static void kick(double[] buf, double start, double vol) {
            int st = (int) (start * SR), n = (int) (0.18 * SR);
            double ph = 0;
            for (int i = 0; i < n && st + i < buf.length; i++) {
                double t = (double) i / SR;
                ph += 2 * Math.PI * (45 + 90 * Math.exp(-t * 30)) / SR;
                buf[st + i] += Math.sin(ph) * vol * Math.exp(-t * 16);
            }
        }

        /** Noise pendek (snare / hi-hat). */
        private static void noise(double[] buf, double start, double dur, double vol, double decay, Random rnd) {
            int st = (int) (start * SR), n = (int) (dur * SR);
            double prev = 0;
            for (int i = 0; i < n && st + i < buf.length; i++) {
                double w = rnd.nextDouble() * 2 - 1, hp = w - prev;
                prev = w;
                buf[st + i] += hp * vol * Math.exp(-(double) i / SR * decay);
            }
        }

        /**
         * Musik main: petualangan ceria-tegang, 126 BPM, 8 bar (~15 detik) lalu berulang.
         * Am - F - C - G - Am - F - G - E: bas, arpeggio, melodi utama, kick, snare, hi-hat.
         */
        static byte[] gameMusic() {
            double beat = 60.0 / 126, bar = beat * 4, e8 = beat / 2;
            int[][] chords = {{57, 60, 64}, {53, 57, 60}, {48, 52, 55}, {55, 59, 62},
                              {57, 60, 64}, {53, 57, 60}, {55, 59, 62}, {52, 56, 59}};
            int[] bass = {45, 41, 48, 43, 45, 41, 43, 40};
            int[][] mel = {                                        // -1 = diam, 8 not per bar
                {76, -1, 72, 74, 76, -1, 79, 76}, {77, -1, 76, 74, 72, -1, 69, -1},
                {72, -1, 74, 76, 79, -1, 76, 74}, {74, -1, 71, 72, 74, -1, -1, -1},
                {76, -1, 72, 74, 76, -1, 81, 79}, {77, -1, 76, 77, 79, -1, 77, 76},
                {74, -1, 76, 74, 71, -1, 67, 71}, {68, -1, 71, -1, 76, -1, -1, -1}};
            int[] arp = {0, 1, 2, 1, 0, 1, 2, 1};
            double[] buf = new double[(int) (bar * chords.length * SR)];
            Random rnd = new Random(5);
            for (int b = 0; b < chords.length; b++) {
                double t0 = b * bar;
                for (int e = 0; e < 8; e++) {                      // bas: delapan not, oktaf bergantian
                    int m = bass[b] + (e % 2 == 1 ? 12 : 0);
                    note(buf, t0 + e * e8, e8 * 0.95, hz(m), 0.32, 0, 0.005, 6.0);
                }
                for (int e = 0; e < 8; e++) {                      // arpeggio lembut di belakang
                    note(buf, t0 + e * e8, e8, hz(chords[b][arp[e]] + 12), 0.10, 1, 0.004, 8.0);
                }
                for (int e = 0; e < 8; e++) {                      // melodi; not ditahan sampai not berikutnya
                    int m = mel[b][e];
                    if (m < 0) continue;
                    int len = 1;
                    while (e + len < 8 && mel[b][e + len] < 0) len++;
                    lead(buf, t0 + e * e8, e8 * len * 0.95, hz(m), 0.16);
                }
                kick(buf, t0, 0.55);
                kick(buf, t0 + 2 * beat, 0.55);
                if (b % 2 == 1) kick(buf, t0 + 3.5 * beat, 0.35);
                noise(buf, t0 + beat, 0.15, 0.16, 25, rnd);          // snare ketukan 2 dan 4
                noise(buf, t0 + 3 * beat, 0.15, 0.16, 25, rnd);
                for (int e = 0; e < 8; e++) noise(buf, t0 + e * e8, 0.04, e % 2 == 1 ? 0.06 : 0.035, 90, rnd);
            }
            return pcm(buf, 9000);
        }

        /**
         * Musik GAME OVER: lambat dan sendu. Am - F - Dm - E, tiap akor 3 detik (12 detik lalu berulang).
         * Pad lembut yang masuk-keluar pelan + melodi lonceng yang turun.
         */
        static byte[] gameOverMusic() {
            double len = 3.0;
            int[][] chords = {{57, 60, 64}, {53, 57, 60}, {50, 53, 57}, {52, 56, 59}};
            int[][] melody = {{76, 72}, {72, 69}, {69, 65}, {68, 64}};
            double[] buf = new double[(int) (len * chords.length * SR)];
            for (int b = 0; b < chords.length; b++) {
                double t0 = b * len;
                int s = (int) (t0 * SR), n = (int) (len * SR);
                for (int m : chords[b]) {
                    for (double detune : new double[]{-0.6, 0.6}) {          // dua suara sedikit fals = hangat
                        double f = hz(m) + detune, ph = 0, step = 2 * Math.PI * f / SR;
                        for (int i = 0; i < n; i++) {
                            double t = (double) i / SR;
                            double env = Math.min(1, t / 0.8) * Math.min(1, (len - t) / 0.9);
                            buf[s + i] += (Math.sin(ph) + 0.2 * Math.sin(2 * ph)) * 0.09 * env;
                            ph += step;
                        }
                    }
                }
                note(buf, t0 + 0.2, 1.4, hz(chords[b][0] - 12), 0.35, 0, 0.05, 1.2);   // bas pelan
                note(buf, t0 + 0.3, 1.4, hz(melody[b][0]), 0.28, 0, 0.004, 1.8);       // lonceng
                note(buf, t0 + 1.8, 1.15, hz(melody[b][1]), 0.24, 0, 0.004, 2.0);
            }
            return pcm(buf, 10000);
        }

        /** Gemuruh arena runtuh: retakan tajam di awal, lalu gemuruh rendah dan batu berjatuhan. */
        static byte[] rumble(int ms) {
            int n = (int) (SR * ms / 1000.0);
            double[] buf = new double[n];
            Random rnd = new Random(21);
            double lp = 0, lp2 = 0;
            for (int i = 0; i < n; i++) {
                double t = (double) i / n, sec = (double) i / SR;
                double env = Math.min(1, sec / 0.05) * Math.pow(1 - t, 1.5);
                double w = rnd.nextDouble() * 2 - 1;
                lp += (w - lp) * 0.04;                             // gemuruh sangat rendah
                lp2 += (w - lp2) * 0.25;
                double crack = sec < 0.12 ? (w - lp2) * Math.exp(-sec * 30) * 1.4 : 0;   // "krak!"
                buf[i] = lp * 5.0 * env + crack + Math.sin(2 * Math.PI * 38 * sec) * 0.25 * env;
            }
            for (int k = 0; k < 9; k++) {                          // batu-batu jatuh berderak
                double at = 0.25 + rnd.nextDouble() * (ms / 1000.0 - 0.6);
                noise(buf, at, 0.08, 0.35 * (1 - at / (ms / 1000.0)), 45, rnd);
            }
            return pcm(buf, 15000);
        }

        /** Siulan jatuh ala kartun: nada turun panjang yang makin pelan. */
        static byte[] fallWhistle(int ms) {
            int n = (int) (SR * ms / 1000.0);
            double[] buf = new double[n];
            double ph = 0;
            for (int i = 0; i < n; i++) {
                double t = (double) i / n;
                ph += 2 * Math.PI * (1100 * Math.pow(0.22, t)) / SR;
                double env = Math.min(1, i / (SR * 0.02)) * (1 - t) * (1 - t * 0.3);
                buf[i] = (Math.sin(ph) + 0.15 * Math.sin(2 * ph)) * env;
            }
            return pcm(buf, 9000);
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
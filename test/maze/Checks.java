package maze;

import java.util.List;

public final class Checks {
    static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

        /** Route valid: endpoint benar, tiap langkah edge sah, jumlah move sesuai. */
    static void requireRoute(Maze m, List<Cell> route, Cell from, Cell to, int moves, String label) {
        require(!route.isEmpty(), label + ": route not empty");
        require(route.get(0).equals(from), label + ": start endpoint");
        require(route.get(route.size() - 1).equals(to), label + ": end endpoint");
        for (int i = 0; i + 1 < route.size(); i++) {
            require(m.neighbours(route.get(i)).contains(route.get(i + 1)), label + ": edge " + i);
        }
        require(route.size() - 1 == moves, label + ": move count");
    }

    static void week2() {
        PathFinder bfs = new BfsFinder();

        // Detour empat move: hint dari (0,0) ke bawah, dari (1,1) ke kanan
        Maze detour = new Maze("S#E", "...");
        requireRoute(detour, bfs.path(detour, detour.start(), detour.exit()),
                detour.start(), detour.exit(), 4, "detour");
        require(bfs.path(detour, detour.start(), detour.exit()).get(1).equals(new Cell(1, 0)),
                "detour: hint from start points down");
        List<Cell> fromMiddle = bfs.path(detour, new Cell(1, 1), detour.exit());
        requireRoute(detour, fromMiddle, new Cell(1, 1), detour.exit(), 2, "detour from (1,1)");
        require(fromMiddle.get(1).equals(new Cell(1, 2)), "detour: hint from (1,1) points right");

        // Cycle, dua shortest path: harus terminate, panjang 2, langkah pertama sah
        Maze loop = new Maze("S.", ".E");
        List<Cell> loopRoute = bfs.path(loop, loop.start(), loop.exit());
        requireRoute(loop, loopRoute, loop.start(), loop.exit(), 2, "loop");
        require(loopRoute.get(1).equals(new Cell(0, 1)) || loopRoute.get(1).equals(new Cell(1, 0)),
                "loop: either first step is legal");

        // Exit tidak terjangkau: route kosong
        Maze blocked = new Maze("S#E");
        require(bfs.path(blocked, blocked.start(), blocked.exit()).isEmpty(), "blocked: empty route");

        // Endpoint sama: singleton, nol move
        List<Cell> same = bfs.path(loop, loop.start(), loop.start());
        require(same.size() == 1 && same.get(0).equals(loop.start()), "equal endpoints: singleton");

        // Maze "SE": kiri dari start dan diagonal tidak berefek; kanan menang; move setelah menang diabaikan
        Maze tiny = new Maze("SE");
        GameState t = new GameState(tiny, bfs);
        require(!t.move(0, -1) && t.moves() == 0 && t.player().equals(tiny.start()), "SE: left from start");
        require(!t.move(1, 1) && t.moves() == 0, "SE: diagonal attempt");
        require(t.move(0, 1) && t.moves() == 1 && t.won(), "SE: right wins in one move");
        require(!t.move(0, -1) && t.moves() == 1 && t.won(), "SE: moves after victory ignored");
        t.reset();
        require(t.player().equals(tiny.start()) && t.moves() == 0 && !t.won(), "SE: restart");

        // Hint lifecycle: hint berulang tidak mengubah state; setelah move, hint baru bersebelahan
        GameState g = new GameState(detour, bfs);
        Cell before = g.player();
        g.route();
        g.route();
        require(g.player().equals(before) && g.moves() == 0, "hint: repeated requests keep state");
        require(g.move(1, 0), "hint: legal step");
        require(g.route().get(1).equals(new Cell(1, 1)), "hint: next hint adjacent to new position");
    }

    static void neighbourChecks() {
        Maze m = new Maze("S#E", "...");
        require(m.neighbours(new Cell(0, 1)).isEmpty(), "A: wall has no neighbours");
        require(m.neighbours(new Cell(-1, 0)).isEmpty(), "A: out of bounds has no neighbours");
        require(m.neighbours(new Cell(0, 0)).equals(List.of(new Cell(1, 0))), "A: corner");
        require(m.neighbours(new Cell(1, 2)).equals(List.of(new Cell(0, 2), new Cell(1, 1))), "A: corner order");
        require(m.neighbours(new Cell(1, 1)).equals(List.of(new Cell(1, 2), new Cell(1, 0))),
            "A: corridor, order is up, right, down, left");

        Maze j = new Maze("S..", "..E");
        require(j.neighbours(new Cell(0, 1)).size() == 3, "A: junction has three neighbours");

        Maze big = new Maze("S.#", "..#", "#.E");
        for (int r = 0; r < big.height(); r++) {
            for (int c = 0; c < big.width(); c++) {
                Cell a = new Cell(r, c);
                for (Cell b : big.neighbours(a)) {
                    require(big.neighbours(b).contains(a), "A: edge must work in both directions");
                }
            }
        }
    }


    static void generatorChecks() {
     PathFinder bfs = new BfsFinder();
        for (int level = 1; level <= 6; level++) {
            for (int i = 0; i < 50; i++) {
                Maze m = MazeApp.generate(level);
                List <Cell> route = bfs.path(m, m.start(), m.exit());
                require(!route.isEmpty(), "generate: level " + level + " must be solvable");
                requireRoute(m, route, m.start(), m.exit(), route.size() - 1, "generate level " + level);
                require(route.size() > 1, "generate: exit must differ from start");
            }
        }
    }

    public static void main(String[] args) {
        Maze m = new Maze("S#E", "...");
        GameState g = new GameState(m, new BfsFinder());
        require(!m.open(new Cell(0, 1)), "wall");
        require(!m.open(new Cell(-1, 0)), "boundary");
        require(m.open(m.exit()), "exit is walkable");
        require(g.moves() == 0 && g.player().equals(m.start()), "initial state");
        System.out.println("Supplied model checks passed.");
        if (args.length == 0) return;
        require(m.neighbours(m.start()).equals(List.of(new Cell(1, 0))), "A: neighbours");
        require(!g.move(0, 1) && g.moves() == 0, "B: wall leaves state unchanged");
        require(g.move(1, 0) && g.moves() == 1, "B: legal move");
        g.reset();
        List<Cell> route = g.route();
        require(route.size() == 5 && route.get(0).equals(m.start())
                && route.get(4).equals(m.exit()), "C: four-step detour");
                System.out.println("First three milestones passed.");
        neighbourChecks();
        System.out.println("Neighbour checks passed.");
        week2();
        System.out.println("Week 2 checks passed.");
        generatorChecks();
        System.out.println("Generator checks passed.");
    }
}
   

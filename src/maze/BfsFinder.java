/**
 * ES234317-Algorithm and Data Structures
 * Semester Ganjil, 2026/2027
 * Group Capstone Project
 * Group #1
 * 1 - 5026251059 - Zafira Najla Rinjani (zfraaa7)
 * 2 - 5026251131 - Najmi Ufaira Azzani (najmiufaira)
 */
package maze;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class BfsFinder implements PathFinder {
    @Override
    public List<Cell> path(Maze maze, Cell from, Cell to) {
        // TODO C: FIFO frontier, discovery record, parents, then route reconstruction.
        if (!maze.open(from) || !maze.open(to)) return List.of();
        if (from.equals(to)) return List.of(from);

        Map<Cell, Cell> parent = new HashMap<>();
        Deque<Cell> queue = new ArrayDeque<>();

        parent.put(from, null);
        queue.add(from);

        while (!queue.isEmpty()) {
            Cell current = queue.poll();
            if (current.equals(to)) break;

            for (Cell next : maze.neighbours(current)) {
                if (!parent.containsKey(next)) {
                    parent.put(next, current);
                    queue.add(next);
                }
            }
        }

        if (!parent.containsKey(to)) return List.of();

        List<Cell> route = new ArrayList<>();
        for (Cell at = to; at != null; at = parent.get(at)) route.add(at);
        Collections.reverse(route);
        return route;
    }
}
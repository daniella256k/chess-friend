package dev.chessfriend.engine;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * A pretend UCI engine, run as a program of its own by UciEngineTest. Searching the start
 * position is slow but alive: silent, yet answering isready. Any other search hangs it.
 */
public class HangingEngine {
    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        boolean hang = false;
        int probes = -1;
        for (String line; (line = in.readLine()) != null; ) {
            if (line.equals("uci")) System.out.println("id name Pretend\nuciok");
            else if (line.startsWith("position")) hang = !line.contains("rnbqkbnr/pppppppp");
            else if (line.startsWith("go")) {
                // Ends by itself after a while, in case nobody kills it.
                if (hang) { Thread.sleep(5_000); return; }
                probes = 0;
            } else if (line.equals("isready")) {
                System.out.println("readyok");
                if (probes >= 0 && ++probes == 3) { System.out.println("bestmove e2e4"); probes = -1; }
            } else if (line.equals("quit")) return;
        }
    }
}

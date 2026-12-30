package app.signals.cryptodesk;

import java.nio.file.*;
import java.util.*;

/** The Java and Python versions must find the same patterns on the same days. */
public final class PatternsTest {
    public static void main(String[] args) throws Exception {
        List<SignalMath.Bar> bars = new ArrayList<>();
        List<Set<String>> want = new ArrayList<>(), got = new ArrayList<>();
        for (String line : Files.readAllLines(Paths.get("test/patterns.csv"))) {
            String[] x = line.split(",", -1);
            double[] n = new double[5];
            for (int i = 0; i < 5; i++) n[i] = Double.parseDouble(x[i]);
            bars.add(new SignalMath.Bar(bars.size() * 86_400L, n[0], n[1], n[2], n[3], n[4]));
            want.add(new TreeSet<>(x[5].isEmpty() ? Collections.emptyList() : Arrays.asList(x[5].split(" "))));
            got.add(new TreeSet<>());
        }
        Set<String> kinds = new TreeSet<>();
        for (Patterns.Hit h : Patterns.detect(bars)) { got.get(h.index).add(h.name); kinds.add(h.name); }
        for (int i = 0; i < want.size(); i++) if (!want.get(i).equals(got.get(i))) throw new AssertionError("day " + i + " Python " + want.get(i) + " Java " + got.get(i));
        for (String kind : kinds) if (Patterns.title(kind).isEmpty() || !Patterns.evidence(kind).startsWith("Textbooks expect")) throw new AssertionError(kind);
        if (!Patterns.evidence("breakout_up_volume").equals("Textbooks expect a rise. Our test found the opposite: 42% did better than the middle coin over the next day (4,821 cases).")
            || !Patterns.weak("breakout_up_volume") || !Patterns.weak("shooting_star") || Patterns.weak("hammer") || !Patterns.evidence("hammer").contains("no clear effect"))
            throw new AssertionError(Patterns.evidence("breakout_up_volume"));
        if (kinds.size() < 34) throw new AssertionError("fixture covers only " + kinds);
        System.out.println("Chart patterns match the research version: " + kinds.size() + " kinds.");
    }
}

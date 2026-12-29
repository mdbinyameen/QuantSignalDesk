package app.signals.cryptodesk;

import java.nio.file.*;
import java.util.*;

/** Replays the Android app's own regime score over daily history. Input lines: day,coin,open,high,low,close,volume,hourlyFunding. */
final class RegimeHistory {
    public static void main(String[] args) throws Exception {
        List<TreeMap<Long, double[]>> coins = new ArrayList<>();
        for (int i = 0; i < 8; i++) coins.add(new TreeMap<>());
        for (String line : Files.readAllLines(Path.of(args[0]))) {
            String[] p = line.split(",", -1);
            double[] v = new double[6];
            for (int i = 0; i < 6; i++) v[i] = p[i + 2].isEmpty() ? Double.NaN : Double.parseDouble(p[i + 2]);
            coins.get(Integer.parseInt(p[1])).put(Long.parseLong(p[0]), v);
        }
        System.out.println("known_at,score,zone");
        for (long day : coins.get(0).keySet()) {
            List<List<SignalMath.Bar>> series = new ArrayList<>();
            double[] funding = new double[8];
            for (int i = 0; i < 8; i++) {
                List<SignalMath.Bar> bars = new ArrayList<>();
                for (Map.Entry<Long, double[]> e : coins.get(i).subMap(day - 719 * 86_400L, true, day, true).entrySet()) {
                    double[] v = e.getValue();
                    bars.add(new SignalMath.Bar(e.getKey(), v[0], v[1], v[2], v[3], v[4]));
                }
                series.add(bars.isEmpty() ? null : bars);
                double[] now = coins.get(i).get(day);
                funding[i] = now == null ? Double.NaN : now[5];
            }
            Research.Regime r = Research.regime(series, funding);
            if (Double.isFinite(r.score)) System.out.println(day + 86_400 + "," + r.score + "," + r.zone);
        }
    }
}

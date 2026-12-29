import java.util.*;
import java.util.function.*;

/**
 * 5000 client cùng lỗi ở t = 0 rồi retry 4 lần. Đếm số lần gọi rơi vào ô 100 ms đông nhất.
 * Chỉ tính toán, không chờ thật. Chạy: java Jitter.java
 */
public class Jitter {
    static final int CLIENTS = 5000, TRIES = 4, BASE = 1000, CAP = 20_000, BUCKET = 100;

    static void run(String name, BiFunction<Random, Integer, Double> wait) {
        var r = new Random(42);
        var hits = new TreeMap<Integer, Integer>();
        for (int c = 0; c < CLIENTS; c++) {
            double t = 0;
            for (int i = 0; i < TRIES; i++) { t += wait.apply(r, i); hits.merge((int) (t / BUCKET), 1, Integer::sum); }
        }
        int peak = Collections.max(hits.values());
        System.out.printf("%-34s ô đông nhất: %5d lần gọi/100 ms, trải trên %4d ô%n", name, peak, hits.size());
    }

    static double exp(int attempt) { return Math.min(CAP, BASE * Math.pow(2, attempt)); }

    public static void main(String[] a) {
        run("Chờ cố định 1 giây", (r, i) -> (double) BASE);
        run("Lũy thừa, không jitter", (r, i) -> exp(i));
        run("Lũy thừa, jitter +-50%", (r, i) -> exp(i) * (0.5 + r.nextDouble()));
        run("Full jitter: 0 .. lũy thừa", (r, i) -> r.nextDouble() * exp(i));
    }
}

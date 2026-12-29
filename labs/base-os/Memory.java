import java.util.*;
import java.util.concurrent.*;

/** Ba thí nghiệm về cache. Không thay được JMH; chênh lệch đủ lớn để nhìn thấy bằng vòng lặp thường. */
public class Memory {
    static volatile long sink;

    public static void main(String[] a) throws Exception {
        walk(); conflict(); sharing();
    }

    /** Cùng số lần đọc, một bên địa chỉ biết trước, một bên phải đọc xong mới biết chỗ kế tiếp. */
    static void walk() {
        int n = 1 << 25;                                   // 128 MB int, lớn hơn L3 của đa số máy
        int[] next = new int[n]; for (int i = 0; i < n; i++) next[i] = i;
        SplittableRandom r = new SplittableRandom(7);      // Sattolo: một chu trình duy nhất qua mọi phần tử
        for (int i = n - 1; i > 0; i--) { int j = r.nextInt(i), t = next[i]; next[i] = next[j]; next[j] = t; }
        double seq = 1e18, ind = 1e18, dep = 1e18;
        for (int k = 0; k < 4; k++) {
            long t0 = System.nanoTime(); sink = sequential(next);
            long t1 = System.nanoTime(); sink = independent(next);
            long t2 = System.nanoTime(); sink = dependent(next, k);
            long t3 = System.nanoTime();
            seq = Math.min(seq, t1 - t0); ind = Math.min(ind, t2 - t1); dep = Math.min(dep, t3 - t2);
        }
        System.out.println("A. Mảng int 128 MB");
        System.out.printf("  tuần tự                       %6.1f ns/lần đọc%n", seq / n);
        System.out.printf("  ngẫu nhiên, địa chỉ độc lập   %6.1f ns/lần đọc%n", ind / STEPS);
        System.out.printf("  ngẫu nhiên, địa chỉ phụ thuộc %6.1f ns/lần đọc%n", dep / STEPS);
    }

    static final int STEPS = 20_000_000;
    static long sequential(int[] m) { long s = 0; for (int v : m) s += v; return s; }
    static long dependent(int[] m, int p) { for (int i = 0; i < STEPS; i++) p = m[p]; return p; }
    static long independent(int[] m) {
        long s = 0, x = 88172645463325252L; int mask = m.length - 1;
        for (int i = 0; i < STEPS; i++) { x ^= x << 13; x ^= x >>> 7; x ^= x << 17; s += m[(int) (x >>> 20) & mask]; }
        return s;
    }

    /** Duyệt theo cột trên mảng phẳng; bước nhảy là lũy thừa 2 làm nhiều hàng rơi vào cùng set của cache. */
    static void conflict() {
        System.out.println("\nB. Duyệt theo cột 512 hàng, mảng phẳng double[]");
        for (int cols : new int[]{0, 512, 520, 1024, 1032}) {
            boolean warm = cols == 0; if (warm) cols = 512;       // lượt đầu để làm nóng, không in
            double[] m = new double[512 * cols]; double best = 1e18;
            for (int rep = 0; rep < 60; rep++) {
                long t0 = System.nanoTime(); double s = 0;
                for (int c = 0; c < 512; c++) for (int r = 0; r < 512; r++) s += m[r * cols + c];
                best = Math.min(best, System.nanoTime() - t0); sink = (long) s;
            }
            if (!warm) System.out.printf("  %4d cột (bước %5d byte): %5.2f ns/phần tử%n", cols, cols * 8, best / (512 * 512));
        }
    }

    static final java.lang.invoke.VarHandle L = java.lang.invoke.MethodHandles.arrayElementVarHandle(long[].class);

    static void sharing() throws Exception {
        System.out.println("\nC. Hai thread, mỗi thread tăng một biến riêng 50 triệu lần");
        for (int gap : new int[]{0, 1, 8, 16, 32}) {
            boolean warm = gap == 0; if (warm) gap = 1; int g = gap;
            long[] v = new long[128]; CountDownLatch go = new CountDownLatch(1); Thread[] t = new Thread[2];
            for (int i = 0; i < 2; i++) { int idx = 32 + i * g; t[i] = new Thread(() -> {
                try { go.await(); } catch (InterruptedException e) { return; }
                for (int k = 0; k < 50_000_000; k++) L.setOpaque(v, idx, (long) L.getOpaque(v, idx) + 1);
            }); t[i].start(); }
            long t0 = System.nanoTime(); go.countDown(); for (Thread x : t) x.join();
            if (!warm) System.out.printf("  cách nhau %3d byte: %5.0f ms%n", gap * 8, (System.nanoTime() - t0) / 1e6);
        }
    }
}

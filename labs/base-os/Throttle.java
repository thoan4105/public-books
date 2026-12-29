/** Mô phỏng CPU quota của cgroup: cùng một lượng việc, đổi số thread và số core của quota.
 *  Tính bằng số học theo bước 0,1 ms, không đo máy của bạn và không cần Linux. */
public class Throttle {
    static final double STEP = 0.1, PERIOD = 100; // ms

    record Result(double wall, int throttled, double longestFreeze) {}

    /** work: tổng CPU-ms; threads: số thread cùng chạy; quota: CPU-ms mỗi period; cores: core của node. */
    static Result run(double work, int threads, double quota, int cores) {
        double left = work, budget = quota, freeze = 0, longest = 0, t = 0;
        int throttled = 0; boolean counted = false;
        for (long i = 0; left > 1e-9; i++) {
            if (i > 0 && i % Math.round(PERIOD / STEP) == 0) { budget = quota; counted = false; }
            if (budget <= 1e-9) {                       // hết quota: cả nhóm đứng yên
                if (!counted) { throttled++; counted = true; }
                freeze += STEP; longest = Math.max(longest, freeze);
            } else {
                double use = Math.min(Math.min(Math.min(threads, cores) * STEP, budget), left);
                left -= use; budget -= use; freeze = 0;
            }
            t += STEP;
        }
        return new Result(t, throttled, longest);
    }

    public static void main(String[] a) {
        System.out.println("A. Ví dụ của Indeed: 1 thread, 200 ms CPU, limit 0,4 CPU");
        print(run(200, 1, 40, 8));
        System.out.println("\nB. Một đợt việc 430 ms CPU, limit 2 CPU, node 64 core");
        for (int n : new int[]{1, 2, 4, 8, 16, 43}) { System.out.printf("  %2d thread: ", n); print(run(430, n, 200, 64)); }
        System.out.println("\nC. Cùng việc đó, 43 thread, tăng dần limit");
        for (int q : new int[]{2, 4, 5, 8}) { System.out.printf("  limit %d CPU: ", q); print(run(430, 43, q * 100, 64)); }
    }

    static void print(Result r) {
        System.out.printf("xong sau %5.0f ms, bị bóp ở %d period, lần đứng yên dài nhất %3.0f ms%n", r.wall, r.throttled, r.longestFreeze);
    }
}

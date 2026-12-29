import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Kiểm tra một lần lúc bắt đầu, ghi sau đó: mô phỏng rút gọn race condition của DynamoDB DNS, 10/2025.
 * Hai worker áp dụng "plan" lên cùng một endpoint; worker chậm cầm plan cũ.
 * Chạy: java StaleCheck.java
 */
public class StaleCheck {
    record Plan(long generation, String ips) {}

    /** Kho lưu plan. put() ghi vô điều kiện; putIfNewer() so thế hệ ngay lúc ghi. */
    static final class Store {
        private Plan current = new Plan(1, "10.0.0.1");
        synchronized Plan get() { return current; }
        synchronized void put(Plan p) { current = p; }
        synchronized boolean putIfNewer(Plan p) {
            if (p.generation() < current.generation()) return false;
            current = p; return true;
        }
        /** Dọn plan quá cũ; nếu plan đang dùng bị xóa thì endpoint trống. */
        synchronized void cleanOlderThan(long g) {
            if (current != null && current.generation() < g) current = null;
        }
    }

    static void run(String title, boolean checkAtWrite) throws Exception {
        var store = new Store();
        var checked = new CountDownLatch(1);
        var newerApplied = new CountDownLatch(1);
        var slowWrote = new CountDownLatch(1);
        System.out.println("== " + title);

        var slow = Thread.ofVirtual().start(() -> {
            var old = new Plan(2, "10.0.0.2");
            boolean newer = old.generation() > store.get().generation();
            System.out.println("chậm : kiểm tra plan 2 mới hơn plan đang dùng? " + newer);
            checked.countDown();
            await(newerApplied);                                  // bị trễ, thế giới đã đổi
            if (checkAtWrite) System.out.println("chậm : ghi plan 2 có điều kiện -> " + (store.putIfNewer(old) ? "được" : "BỊ TỪ CHỐI"));
            else { store.put(old); System.out.println("chậm : ghi plan 2 (tin kết quả kiểm tra cũ)"); }
            slowWrote.countDown();
        });
        var fast = Thread.ofVirtual().start(() -> {
            await(checked);
            store.put(new Plan(9, "10.0.0.9"));
            System.out.println("nhanh: ghi plan 9");
            newerApplied.countDown();
            await(slowWrote);
            store.cleanOlderThan(8);
            System.out.println("nhanh: dọn mọi plan cũ hơn thế hệ 8");
        });
        slow.join(); fast.join();
        System.out.println("kết quả: endpoint -> " + (store.get() == null ? "RỖNG" : store.get()) + "\n");
    }

    static void await(CountDownLatch l) {
        try { l.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
    }

    public static void main(String[] a) throws Exception {
        run("Kiểm tra lúc bắt đầu", false);
        run("Kiểm tra ngay lúc ghi", true);
    }
}

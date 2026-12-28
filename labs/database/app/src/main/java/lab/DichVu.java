package lab;

import java.io.IOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
class DichVu {
    final JdbcTemplate jdbc;
    DichVu(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    boolean goiNoiBo() { return coTransaction(); }          // gọi qua this: không qua proxy

    @Transactional
    public boolean coTransaction() { return TransactionSynchronizationManager.isActualTransactionActive(); }

    @Transactional
    public void loiChecked() throws IOException {
        jdbc.update("INSERT INTO lab_t VALUES ('checked')");
        throw new IOException("lỗi checked");
    }

    @Transactional
    public void loiRuntime() {
        jdbc.update("INSERT INTO lab_t VALUES ('runtime')");
        throw new IllegalStateException("lỗi runtime");
    }

    @Transactional(readOnly = true)
    public String chiDoc() { return jdbc.queryForObject("SHOW transaction_read_only", String.class); }

    @Transactional(readOnly = true)
    public void ghiTrongChiDoc() { jdbc.update("INSERT INTO lab_t VALUES ('readonly')"); }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ghiNhatKy() { jdbc.update("INSERT INTO lab_t VALUES ('nhat ky')"); }
}

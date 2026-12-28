package lab;

import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.List;

class Entities {
    @Entity(name = "KhoaIdentity") @Table(name = "lab_identity")
    static class KhoaIdentity {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        String ten = "x";
    }

    @Entity(name = "KhoaSequence") @Table(name = "lab_sequence")
    static class KhoaSequence {
        @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "s")
        @SequenceGenerator(name = "s", sequenceName = "lab_seq", allocationSize = 50) Long id;
        String ten = "x";
    }

    @Entity(name = "Don") @Table(name = "lab_don")
    static class Don {
        @Id Long id;
        @Version int phienBan;
        int soTien;
        @OneToMany(mappedBy = "don", cascade = CascadeType.PERSIST) List<Dong> dongs = new ArrayList<>();
    }

    @Entity(name = "Dong") @Table(name = "lab_dong")
    static class Dong {
        @Id Long id;
        @ManyToOne(fetch = FetchType.LAZY) Don don;
    }
}

import org.apache.avro.*;
import org.apache.avro.SchemaCompatibility.SchemaCompatibilityType;

/** Avro nói gì về: chuỗi v1 -> v2 -> v3, đổi tên field, và đổi nghĩa. */
class Lab8Schema {
    static Schema of(String... fields) {
        return new Schema.Parser().parse("{\"type\":\"record\",\"name\":\"OrderPlaced\",\"fields\":[" + String.join(",", fields) + "]}");
    }

    static final String ID = "{\"name\":\"orderId\",\"type\":\"string\"}";
    static final String TOTAL = "{\"name\":\"totalVnd\",\"type\":\"long\",\"doc\":\"KHÔNG gồm phí giao\"}";
    static final String TOTAL_NEW_MEANING = "{\"name\":\"totalVnd\",\"type\":\"long\",\"doc\":\"CÓ gồm phí giao\"}";
    static final String FEE_DEFAULT = "{\"name\":\"feeVnd\",\"type\":\"long\",\"default\":0}";
    static final String FEE = "{\"name\":\"feeVnd\",\"type\":\"long\"}";
    static final String RENAMED = "{\"name\":\"totalAmount\",\"type\":\"long\"}";
    static final String ALIASED = "{\"name\":\"totalAmount\",\"type\":\"long\",\"aliases\":[\"totalVnd\"]}";

    public static void main(String[] a) {
        Schema v1 = of(ID, TOTAL), v2 = of(ID, TOTAL, FEE_DEFAULT), v3 = of(ID, TOTAL, FEE);
        show("v2 đọc dữ liệu v1", v2, v1);
        show("v3 đọc dữ liệu v2", v3, v2);
        show("v3 đọc dữ liệu v1 (chỉ mode TRANSITIVE xét)", v3, v1);
        show("đổi tên totalVnd -> totalAmount", of(ID, RENAMED), v1);
        show("đổi tên, có aliases", of(ID, ALIASED), v1);
        show("giữ tên, ĐỔI NGHĨA totalVnd", of(ID, TOTAL_NEW_MEANING), v1);
    }

    static void show(String name, Schema reader, Schema writer) {
        boolean ok = SchemaCompatibility.checkReaderWriterCompatibility(reader, writer).getType() == SchemaCompatibilityType.COMPATIBLE;
        System.out.printf("  %-45s %s%n", name, ok ? "tương thích" : "KHÔNG tương thích");
    }
}

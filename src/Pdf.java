import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Writes a simple one-page text PDF by hand (no libraries). Output is ASCII only. */
public final class Pdf {

    public static byte[] ticket(List<String> lines) {
        StringBuilder c = new StringBuilder();
        c.append("BT /F2 22 Tf 50 790 Td (").append(pdfText(lines.get(0))).append(") Tj ET\n");
        c.append("0.96 0.27 0.39 rg 50 772 495 2 re f 0 g\n");
        c.append("BT /F1 12 Tf 50 745 Td 18 TL\n");
        for (int i = 1; i < lines.size(); i++) c.append('(').append(pdfText(lines.get(i))).append(") '\n");
        c.append("ET\n");
        String content = c.toString();

        List<String> objs = List.of(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R "
              + "/Resources << /Font << /F1 5 0 R /F2 6 0 R >> >> >>",
            "<< /Length " + content.length() + " >>\nstream\n" + content + "endstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < objs.size(); i++) {
            offsets.add(out.size());
            write(out, (i + 1) + " 0 obj\n" + objs.get(i) + "\nendobj\n");
        }
        int xref = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objs.size() + 1) + "\n0000000000 65535 f \n");
        for (int off : offsets) x.append(String.format("%010d 00000 n \n", off));
        x.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n")
         .append(xref).append("\n%%EOF\n");
        write(out, x.toString());
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
        out.write(b, 0, b.length);
    }

    /** Escapes parentheses and backslashes; replaces non-ASCII with '?'. */
    private static String pdfText(String s) {
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (ch > 126 || ch < 32) sb.append('?');
            else if (ch == '(' || ch == ')' || ch == '\\') sb.append('\\').append(ch);
            else sb.append(ch);
        }
        return sb.toString();
    }
}

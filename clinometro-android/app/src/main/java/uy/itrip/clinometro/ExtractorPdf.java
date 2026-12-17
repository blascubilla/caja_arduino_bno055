package uy.itrip.clinometro;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Saca las palabras de cada página de un PDF con su posición, para que Plano las analice. */
final class ExtractorPdf extends PDFTextStripper {
    private List<Plano.Palabra> actual;

    private ExtractorPdf() throws IOException {
        super();
        setSortByPosition(true);
    }

    static List<List<Plano.Palabra>> leer(InputStream in) throws IOException {
        List<List<Plano.Palabra>> paginas = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(in)) {
            ExtractorPdf e = new ExtractorPdf();
            for (int i = 1; i <= doc.getNumberOfPages(); i++) {
                e.actual = new ArrayList<>();
                e.setStartPage(i);
                e.setEndPage(i);
                e.getText(doc);
                paginas.add(e.actual);
            }
        }
        return paginas;
    }

    @Override
    protected void writeString(String texto, List<TextPosition> pos) {
        StringBuilder sb = new StringBuilder();
        float x0 = 0, x1 = 0, top = 0;
        for (TextPosition t : pos) {
            String u = t.getUnicode();
            boolean blanco = u == null || u.trim().isEmpty();
            float tx0 = t.getXDirAdj(), tx1 = tx0 + t.getWidthDirAdj();
            boolean hueco = sb.length() > 0 && tx0 - x1 > Math.max(1.2f, t.getWidthDirAdj() * 0.6f);
            if ((blanco || hueco) && sb.length() > 0) {
                actual.add(new Plano.Palabra(sb.toString(), x0, x1, top));
                sb.setLength(0);
            }
            if (blanco) continue;
            if (sb.length() == 0) {
                x0 = tx0;
                top = t.getYDirAdj() - t.getHeightDir();
            }
            sb.append(u);
            x1 = tx1;
        }
        if (sb.length() > 0) actual.add(new Plano.Palabra(sb.toString(), x0, x1, top));
    }
}

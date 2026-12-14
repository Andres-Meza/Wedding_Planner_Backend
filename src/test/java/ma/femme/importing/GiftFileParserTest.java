package ma.femme.importing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import ma.femme.exception.GiftImportException;
import ma.femme.importing.GiftFileParser.GiftRow;

class GiftFileParserTest {

  private final GiftFileParser parser = new GiftFileParser();

  @Test
  void readsACommaSeparatedCsv() {
    List<GiftRow> rows = parseCsv("categoria,nombre,cantidad\nElectrodomésticos,Nevera,1\n");

    assertThat(rows).containsExactly(new GiftRow(2, "Electrodomésticos", "Nevera", 1));
  }

  @Test
  void readsTheSemicolonCsvThatSpanishExcelSavesWithBomAndAccents() {
    String csv = "﻿Categoría;Nombre;Cantidad\r\nCocina;\"Ollas; acero\";3\r\n";

    assertThat(parseCsv(csv)).containsExactly(new GiftRow(2, "Cocina", "Ollas; acero", 3));
  }

  @Test
  void acceptsCsvSavedAsWindows1252() {
    byte[] content = "categoria;nombre;cantidad\nCocina;Sartén;1\n"
        .getBytes(Charset.forName("windows-1252"));

    assertThat(parser.parse("regalos.csv", content))
        .containsExactly(new GiftRow(2, "Cocina", "Sartén", 1));
  }

  @Test
  void columnsCanComeInAnyOrderAndBlankRowsAreSkipped() {
    String csv = "Cantidad,Producto,Category\n\n2,\"Juego \"\"premium\"\"\",  Hogar   y  deco \n,,\n";

    assertThat(parseCsv(csv)).containsExactly(new GiftRow(3, "Hogar y deco", "Juego \"premium\"", 2));
  }

  @Test
  void readsTheFirstSheetOfAnXlsx() throws IOException {
    byte[] xlsx = xlsx(new Object[][] {
        { "Categoría", "Nombre", "Cantidad" },
        { "Electrodomésticos", "Nevera", 1 },
        { "Cocina", "Vajilla", 12 },
    });

    assertThat(parser.parse("Regalos.XLSX", xlsx)).containsExactly(
        new GiftRow(2, "Electrodomésticos", "Nevera", 1),
        new GiftRow(3, "Cocina", "Vajilla", 12));
  }

  @Test
  void reportsEveryInvalidRowWithItsNumber() {
    String csv = "categoria,nombre,cantidad\n"
        + ",Nevera,1\n"
        + "Cocina,,1\n"
        + "Cocina,Ollas,0\n"
        + "Cocina,Vajilla,dos\n"
        + "Cocina,Taza,1001\n"
        + "Cocina,Vajilla Fina,1\n"
        + "COCINA,vajilla fina,2\n";

    assertThatThrownBy(() -> parseCsv(csv))
        .isInstanceOfSatisfying(GiftImportException.class, e -> assertThat(e.getErrors())
            .containsExactly(
                "Fila 2: falta la categoría.",
                "Fila 3: falta el nombre.",
                "Fila 4: la cantidad debe ser un número entero entre 1 y 1000.",
                "Fila 5: la cantidad debe ser un número entero entre 1 y 1000.",
                "Fila 6: la cantidad debe ser un número entero entre 1 y 1000.",
                "Fila 8: «vajilla fina» en «COCINA» está repetido (ya aparece en la fila 7)."));
  }

  @Test
  void rejectsLabelsLongerThanTheColumns() {
    String csv = "categoria,nombre,cantidad\n" + "c".repeat(101) + "," + "n".repeat(151) + ",1\n";

    assertThatThrownBy(() -> parseCsv(csv))
        .isInstanceOfSatisfying(GiftImportException.class, e -> assertThat(e.getErrors())
            .containsExactly(
                "Fila 2: la categoría supera los 100 caracteres.",
                "Fila 2: el nombre supera los 150 caracteres."));
  }

  @Test
  void requiresTheThreeColumnsInTheHeader() {
    assertThatThrownBy(() -> parseCsv("categoria,producto\nCocina,Ollas\n"))
        .isInstanceOfSatisfying(GiftImportException.class, e -> assertThat(e.getErrors())
            .singleElement().asString().contains("Falta: cantidad"));
  }

  @Test
  void rejectsEmptyFilesAndFilesWithoutGifts() {
    assertImportError("regalos.csv", new byte[0], "El archivo está vacío.");
    assertImportError("regalos.csv", bytes("\n\n"), "El archivo está vacío.");
    assertImportError("regalos.csv", bytes("categoria,nombre,cantidad\n"),
        "El archivo no tiene regalos debajo del encabezado.");
  }

  @Test
  void validatesTypeBySizeExtensionAndRealContent() throws IOException {
    assertImportError("regalos.csv", new byte[(int) GiftFileParser.MAX_FILE_BYTES + 1],
        "El archivo supera el tamaño máximo de 1 MB.");
    assertImportError("regalos.pdf", bytes("x"), "Formato no compatible. Sube un archivo .xlsx o .csv.");
    assertImportError("regalos", bytes("x"), "Formato no compatible. Sube un archivo .xlsx o .csv.");
    assertImportError("regalos.xls", bytes("x"),
        "El formato .xls (Excel 97-2003) no es compatible. Guárdalo como .xlsx o .csv.");
    // Extensión .xlsx pero el contenido es texto.
    assertImportError("regalos.xlsx", bytes("categoria,nombre,cantidad"),
        "El archivo no es un Excel (.xlsx) válido.");
    // Zip válido que no es un libro de Excel.
    assertImportError("regalos.xlsx", new byte[] { 'P', 'K', 3, 4, 0, 0, 0 },
        "No pudimos leer el archivo de Excel. Verifica que no esté dañado ni protegido.");
    // Un Excel renombrado a .csv.
    assertImportError("regalos.csv", xlsx(new Object[][] { { "a" } }),
        "El archivo parece un Excel con extensión .csv. Súbelo como .xlsx.");
    assertImportError("regalos.csv", new byte[] { 'a', 0, 'b' },
        "El archivo no es un CSV de texto válido.");
    assertImportError("regalos.csv", bytes("categoria,nombre,cantidad\n\"Cocina,Ollas,1\n"),
        "El CSV tiene comillas sin cerrar.");
  }

  @Test
  void limitsTheNumberOfRows() {
    StringBuilder csv = new StringBuilder("categoria,nombre,cantidad\n");
    for (int i = 0; i <= GiftFileParser.MAX_ROWS; i++) {
      csv.append("Hogar,Regalo ").append(i).append(",1\n");
    }

    assertImportError("regalos.csv", bytes(csv.toString()),
        "El archivo supera el máximo de 500 regalos por importación.");
  }

  @Test
  void summarizesLongErrorLists() {
    StringBuilder csv = new StringBuilder("categoria,nombre,cantidad\n");
    for (int i = 0; i < GiftFileParser.MAX_REPORTED_ERRORS + 5; i++) {
      csv.append("Hogar,Regalo ").append(i).append(",0\n");
    }

    assertThatThrownBy(() -> parseCsv(csv.toString()))
        .isInstanceOfSatisfying(GiftImportException.class, e -> {
          assertThat(e.getErrors()).hasSize(GiftFileParser.MAX_REPORTED_ERRORS + 1);
          assertThat(e.getErrors().getLast()).isEqualTo("… y 5 errores más.");
        });
  }

  private List<GiftRow> parseCsv(String csv) {
    return parser.parse("regalos.csv", bytes(csv));
  }

  private void assertImportError(String filename, byte[] content, String message) {
    assertThatThrownBy(() -> parser.parse(filename, content))
        .isInstanceOfSatisfying(GiftImportException.class,
            e -> assertThat(e.getErrors()).containsExactly(message));
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static byte[] xlsx(Object[][] cells) throws IOException {
    try (XSSFWorkbook workbook = new XSSFWorkbook();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Sheet sheet = workbook.createSheet("Regalos");
      for (int r = 0; r < cells.length; r++) {
        Row row = sheet.createRow(r);
        for (int c = 0; c < cells[r].length; c++) {
          Object value = cells[r][c];
          if (value instanceof Number number) {
            row.createCell(c).setCellValue(number.doubleValue());
          } else {
            row.createCell(c).setCellValue(String.valueOf(value));
          }
        }
      }
      workbook.write(out);
      return out.toByteArray();
    }
  }
}

package ma.femme.importing;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import ma.femme.entity.Gift;
import ma.femme.exception.GiftImportException;
import ma.femme.service.GiftText;

/**
 * Lee la lista de regalos desde un archivo .xlsx o .csv con las columnas
 * categoría, nombre y cantidad (en cualquier orden; la primera fila con
 * contenido es el encabezado). Valida tamaño, tipo real del contenido (no se
 * confía en la extensión ni en el Content-Type que envía el navegador) y cada
 * fila. Si hay errores lanza GiftImportException con TODOS ellos, para que el
 * archivo se corrija de una vez.
 */
@Component
public class GiftFileParser {

  public static final long MAX_FILE_BYTES = 1024 * 1024;
  public static final int MAX_ROWS = 500;
  // Errores que se devuelven como máximo (el resto se resume).
  static final int MAX_REPORTED_ERRORS = 30;

  private static final Pattern INTEGER = Pattern.compile("\\d{1,6}");
  private static final byte[] ZIP_MAGIC = { 'P', 'K', 3, 4 };
  private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

  private static final Set<String> CATEGORY_HEADERS = Set.of("categoria", "category");
  private static final Set<String> NAME_HEADERS =
      Set.of("nombre", "name", "producto", "elemento", "regalo");
  private static final Set<String> QUANTITY_HEADERS = Set.of("cantidad", "quantity", "cant");

  // Una fila válida del archivo; rowNumber es la fila tal como la ve el admin.
  public record GiftRow(int rowNumber, String category, String name, int quantity) {
  }

  // Fila cruda: número de fila (1 = primera) y sus celdas como texto.
  private record RawRow(int number, List<String> cells) {
    boolean isBlank() {
      return cells.stream().allMatch(cell -> cell == null || cell.isBlank());
    }
  }

  public List<GiftRow> parse(String filename, byte[] content) {
    if (content == null || content.length == 0) {
      throw new GiftImportException("El archivo está vacío.");
    }
    if (content.length > MAX_FILE_BYTES) {
      throw new GiftImportException("El archivo supera el tamaño máximo de 1 MB.");
    }

    String extension = extensionOf(filename);
    List<RawRow> rows = switch (extension) {
      case "xlsx" -> readXlsx(content);
      case "csv" -> readCsv(content);
      case "xls" -> throw new GiftImportException(
          "El formato .xls (Excel 97-2003) no es compatible. Guárdalo como .xlsx o .csv.");
      default -> throw new GiftImportException(
          "Formato no compatible. Sube un archivo .xlsx o .csv.");
    };

    return toGiftRows(rows);
  }

  // --- Lectura de cada formato --------------------------------------------

  private List<RawRow> readXlsx(byte[] content) {
    if (!startsWith(content, ZIP_MAGIC)) {
      throw new GiftImportException("El archivo no es un Excel (.xlsx) válido.");
    }

    // POI aplica por defecto la protección contra "zip bombs" (ZipSecureFile).
    try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
      if (workbook.getNumberOfSheets() == 0) {
        throw new GiftImportException("El archivo de Excel no tiene hojas.");
      }

      Sheet sheet = workbook.getSheetAt(0);
      DataFormatter formatter = new DataFormatter(Locale.ROOT);
      FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
      List<RawRow> rows = new ArrayList<>();

      int nonBlank = 0;
      for (int r = 0; r <= sheet.getLastRowNum(); r++) {
        Row row = sheet.getRow(r);
        if (row == null) {
          continue;
        }
        List<String> cells = new ArrayList<>();
        for (int c = 0; c < Math.max(row.getLastCellNum(), 0); c++) {
          Cell cell = row.getCell(c);
          cells.add(cell == null ? "" : formatter.formatCellValue(cell, evaluator));
        }
        RawRow raw = new RawRow(r + 1, cells);
        rows.add(raw);
        // Encabezado + MAX_ROWS + una de más basta para detectar el exceso.
        if (!raw.isBlank() && ++nonBlank > MAX_ROWS + 1) {
          break;
        }
      }
      return rows;
    } catch (GiftImportException e) {
      throw e;
    } catch (Exception e) {
      throw new GiftImportException(
          "No pudimos leer el archivo de Excel. Verifica que no esté dañado ni protegido.");
    }
  }

  private List<RawRow> readCsv(byte[] content) {
    if (startsWith(content, ZIP_MAGIC)) {
      throw new GiftImportException(
          "El archivo parece un Excel con extensión .csv. Súbelo como .xlsx.");
    }

    String text = decode(content);
    if (text.indexOf('\0') >= 0) {
      throw new GiftImportException("El archivo no es un CSV de texto válido.");
    }
    if (text.startsWith("﻿")) {
      text = text.substring(1);
    }

    char delimiter = detectDelimiter(text);
    List<RawRow> rows = new ArrayList<>();
    List<String> cells = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean quoted = false;
    int rowNumber = 1;
    int nonBlank = 0;

    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (quoted) {
        if (c == '"') {
          if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
            field.append('"');
            i++;
          } else {
            quoted = false;
          }
        } else {
          field.append(c);
        }
      } else if (c == '"') {
        quoted = true;
      } else if (c == delimiter) {
        cells.add(field.toString());
        field.setLength(0);
      } else if (c == '\n' || c == '\r') {
        if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
          i++;
        }
        cells.add(field.toString());
        field.setLength(0);
        RawRow raw = new RawRow(rowNumber++, cells);
        rows.add(raw);
        cells = new ArrayList<>();
        if (!raw.isBlank() && ++nonBlank > MAX_ROWS + 1) {
          return rows;
        }
      } else {
        field.append(c);
      }
    }

    if (quoted) {
      throw new GiftImportException("El CSV tiene comillas sin cerrar.");
    }
    if (field.length() > 0 || !cells.isEmpty()) {
      cells.add(field.toString());
      rows.add(new RawRow(rowNumber, cells));
    }
    return rows;
  }

  // Excel en español guarda los CSV como Windows-1252 salvo que se elija
  // "CSV UTF-8": se intenta UTF-8 estricto y, si no es válido, Windows-1252.
  private String decode(byte[] content) {
    try {
      return StandardCharsets.UTF_8.newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(content))
          .toString();
    } catch (CharacterCodingException e) {
      return new String(content, WINDOWS_1252);
    }
  }

  // El separador más frecuente en la primera línea: ";" (Excel en español),
  // "," o tabulador. Por defecto ",".
  private char detectDelimiter(String text) {
    int end = text.indexOf('\n');
    String firstLine = end < 0 ? text : text.substring(0, end);
    char best = ',';
    long bestCount = 0;
    for (char candidate : new char[] { ',', ';', '\t' }) {
      long count = firstLine.chars().filter(ch -> ch == candidate).count();
      if (count > bestCount) {
        best = candidate;
        bestCount = count;
      }
    }
    return best;
  }

  // --- Validación de filas -------------------------------------------------

  private List<GiftRow> toGiftRows(List<RawRow> rows) {
    List<RawRow> nonBlank = rows.stream().filter(row -> !row.isBlank()).toList();
    if (nonBlank.isEmpty()) {
      throw new GiftImportException("El archivo está vacío.");
    }

    RawRow header = nonBlank.get(0);
    Map<String, Integer> columns = mapColumns(header);
    List<RawRow> dataRows = nonBlank.subList(1, nonBlank.size());

    if (dataRows.isEmpty()) {
      throw new GiftImportException("El archivo no tiene regalos debajo del encabezado.");
    }
    if (dataRows.size() > MAX_ROWS) {
      throw new GiftImportException(
          "El archivo supera el máximo de " + MAX_ROWS + " regalos por importación.");
    }

    List<String> errors = new ArrayList<>();
    List<GiftRow> gifts = new ArrayList<>();
    Map<String, Integer> firstRowByKey = new HashMap<>();

    for (RawRow row : dataRows) {
      String category = GiftText.normalizeLabel(cell(row, columns.get("category")));
      String name = GiftText.normalizeLabel(cell(row, columns.get("name")));
      String rawQuantity = cell(row, columns.get("quantity")).trim();
      int errorsBefore = errors.size();

      validateLabel(errors, row, "la categoría", category, Gift.CATEGORY_MAX_LENGTH);
      validateLabel(errors, row, "el nombre", name, Gift.NAME_MAX_LENGTH);
      Integer quantity = parseQuantity(rawQuantity);
      if (quantity == null) {
        errors.add("Fila " + row.number() + ": la cantidad debe ser un número entero entre 1 y "
            + Gift.MAX_QUANTITY + ".");
      }

      if (errors.size() == errorsBefore) {
        String key = (category + "\u0000" + name).toLowerCase(Locale.ROOT);
        Integer firstRow = firstRowByKey.putIfAbsent(key, row.number());
        if (firstRow != null) {
          errors.add("Fila " + row.number() + ": «" + name + "» en «" + category
              + "» está repetido (ya aparece en la fila " + firstRow + ").");
        } else {
          gifts.add(new GiftRow(row.number(), category, name, quantity));
        }
      }
    }

    if (!errors.isEmpty()) {
      throw new GiftImportException(summarize(errors));
    }
    return gifts;
  }

  private Map<String, Integer> mapColumns(RawRow header) {
    Map<String, Integer> columns = new HashMap<>();
    for (int i = 0; i < header.cells().size(); i++) {
      String title = normalizeHeader(header.cells().get(i));
      if (CATEGORY_HEADERS.contains(title)) {
        columns.putIfAbsent("category", i);
      } else if (NAME_HEADERS.contains(title)) {
        columns.putIfAbsent("name", i);
      } else if (QUANTITY_HEADERS.contains(title)) {
        columns.putIfAbsent("quantity", i);
      }
    }

    List<String> missing = new ArrayList<>();
    if (!columns.containsKey("category")) {
      missing.add("categoría");
    }
    if (!columns.containsKey("name")) {
      missing.add("nombre");
    }
    if (!columns.containsKey("quantity")) {
      missing.add("cantidad");
    }
    if (!missing.isEmpty()) {
      throw new GiftImportException("Fila " + header.number()
          + ": el encabezado debe tener las columnas categoría, nombre y cantidad. Falta: "
          + String.join(", ", missing) + ".");
    }
    return columns;
  }

  private void validateLabel(List<String> errors, RawRow row, String field, String value,
      int maxLength) {
    if (value == null) {
      errors.add("Fila " + row.number() + ": falta " + field + ".");
    } else if (value.length() > maxLength) {
      errors.add("Fila " + row.number() + ": " + field + " supera los " + maxLength
          + " caracteres.");
    }
  }

  private Integer parseQuantity(String raw) {
    if (!INTEGER.matcher(raw).matches()) {
      return null;
    }
    int value = Integer.parseInt(raw);
    return value >= 1 && value <= Gift.MAX_QUANTITY ? value : null;
  }

  private List<String> summarize(List<String> errors) {
    if (errors.size() <= MAX_REPORTED_ERRORS) {
      return errors;
    }
    List<String> shown = new ArrayList<>(errors.subList(0, MAX_REPORTED_ERRORS));
    shown.add("… y " + (errors.size() - MAX_REPORTED_ERRORS) + " errores más.");
    return shown;
  }

  // --- Utilidades ----------------------------------------------------------

  private static String cell(RawRow row, int index) {
    if (index >= row.cells().size()) {
      return "";
    }
    String value = row.cells().get(index);
    return value == null ? "" : value;
  }

  private static String normalizeHeader(String raw) {
    if (raw == null) {
      return "";
    }
    String withoutAccents = Normalizer.normalize(raw.strip(), Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "");
    return withoutAccents.toLowerCase(Locale.ROOT).replace("﻿", "");
  }

  private static String extensionOf(String filename) {
    if (filename == null) {
      return "";
    }
    int dot = filename.lastIndexOf('.');
    return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT).strip();
  }

  private static boolean startsWith(byte[] content, byte[] prefix) {
    if (content.length < prefix.length) {
      return false;
    }
    for (int i = 0; i < prefix.length; i++) {
      if (content[i] != prefix[i]) {
        return false;
      }
    }
    return true;
  }
}

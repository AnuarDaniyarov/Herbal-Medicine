package kz.iitu.medicineplatform.ml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Minimal reader for the quoted CSV files produced by the import scripts. */
public final class CsvTable {

    private final Map<String, Integer> columns = new HashMap<>();
    private final List<String[]> rows = new ArrayList<>();

    private CsvTable() {}

    public static CsvTable read(Path file) throws IOException {
        CsvTable table = new CsvTable();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (lines.isEmpty()) {
            return table;
        }
        String[] header = splitLine(lines.get(0));
        for (int i = 0; i < header.length; i++) {
            table.columns.put(header[i], i);
        }
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) continue;
            table.rows.add(splitLine(lines.get(i)));
        }
        return table;
    }

    public List<String[]> rows() {
        return rows;
    }

    public String value(String[] row, String column) {
        Integer index = columns.get(column);
        if (index == null) {
            throw new IllegalArgumentException("Unknown column '" + column + "'; have " + columns.keySet());
        }
        return index < row.length ? row[index] : "";
    }

    /** Splits one CSV line, honouring double quotes and doubled quotes inside them. */
    private static String[] splitLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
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
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
            } else {
                field.append(c);
            }
        }
        fields.add(field.toString());
        return fields.toArray(String[]::new);
    }
}

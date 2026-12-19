package vladyslav.stasyshyn.couple_movie.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks a database that has tables but no Flyway history before Flyway baselines it at version 1.
 * Such a database was created by the old app (Hibernate ddl-auto, before PR #58); V1 is skipped there and
 * V2.. run on top, so it must have the V1 schema. If it does not (wrong database, a half-applied manual change,
 * an old vector_store with another vector size), startup stops before any migration runs.
 * The expected shape lives in {@code db/v1-shape.txt}; a test regenerates it from V1__baseline.sql.
 */
@Slf4j
public final class LegacySchemaGuard {

    static final String SHAPE_RESOURCE = "db/v1-shape.txt";
    private static final Pattern VARCHAR = Pattern.compile("character varying\\((\\d+)\\)");
    private static final Pattern ENUM_CHECK =
            Pattern.compile("^CHECK \\(\\(\\((\\w+)\\)::text = ANY \\(\\(ARRAY\\[(.*)]\\)::text\\[]\\)\\)\\)$");
    private static final Pattern ENUM_VALUE = Pattern.compile("'([^']*)'::character varying");

    record Column(String table, String name, String type, boolean notNull, boolean hasDefault) {
    }

    /** Columns (table.column) and enum-like check constraints (table.column to allowed values) of a schema. */
    record Shape(Map<String, Column> columns, Map<String, TreeSet<String>> enums) {

        static Shape read(JdbcTemplate jdbc) {
            Map<String, Column> columns = new LinkedHashMap<>();
            jdbc.query("""
                    select c.relname, a.attname, format_type(a.atttypid, a.atttypmod), a.attnotnull,
                           (a.atthasdef or a.attidentity <> '')
                    from pg_attribute a
                    join pg_class c on c.oid = a.attrelid
                    where c.relnamespace = current_schema()::regnamespace and c.relkind in ('r', 'p')
                      and a.attnum > 0 and not a.attisdropped
                    order by 1, 2""", rs -> {
                Column col = new Column(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4),
                        rs.getBoolean(5));
                columns.put(col.table() + "." + col.name(), col);
            });
            Map<String, TreeSet<String>> enums = new LinkedHashMap<>();
            jdbc.query("""
                    select c.relname, pg_get_constraintdef(k.oid)
                    from pg_constraint k join pg_class c on c.oid = k.conrelid
                    where c.relnamespace = current_schema()::regnamespace and k.contype = 'c'
                    order by 1, 2""", rs -> {
                Matcher m = ENUM_CHECK.matcher(rs.getString(2));
                if (m.matches()) {
                    TreeSet<String> values = new TreeSet<>();
                    Matcher v = ENUM_VALUE.matcher(m.group(2));
                    while (v.find()) {
                        values.add(v.group(1));
                    }
                    enums.put(rs.getString(1) + "." + m.group(1), values);
                }
            });
            return new Shape(columns, enums);
        }

        /** One line per column and enum; the format of {@code db/v1-shape.txt}. */
        String format() {
            StringBuilder out = new StringBuilder();
            columns.values().forEach(c -> out.append("column|").append(c.table()).append('|').append(c.name())
                    .append('|').append(c.type()).append('|').append(c.notNull() ? "not null" : "null").append('\n'));
            enums.forEach((key, values) -> out.append("enum|").append(key.replace('.', '|')).append('|')
                    .append(String.join(",", values)).append('\n'));
            return out.toString();
        }

        static Shape parse(String text) {
            Map<String, Column> columns = new LinkedHashMap<>();
            Map<String, TreeSet<String>> enums = new LinkedHashMap<>();
            for (String line : text.split("\n")) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] f = line.split("\\|");
                if (f[0].equals("column")) {
                    columns.put(f[1] + "." + f[2], new Column(f[1], f[2], f[3], f[4].equals("not null"), false));
                } else {
                    enums.put(f[1] + "." + f[2], new TreeSet<>(List.of(f[3].split(","))));
                }
            }
            return new Shape(columns, enums);
        }
    }

    private LegacySchemaGuard() {
    }

    /**
     * Runs the check only when the schema has tables and no {@code flyway_schema_history}, which is exactly when
     * baseline-on-migrate would mark it as version 1. Throws, listing every problem, if it does not match V1.
     */
    public static void checkBeforeBaseline(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Boolean needsBaseline = jdbc.queryForObject("""
                select not exists (select 1 from pg_class where relname = 'flyway_schema_history'
                                     and relnamespace = current_schema()::regnamespace)
                   and exists (select 1 from pg_class where relkind in ('r', 'p')
                                 and relnamespace = current_schema()::regnamespace)""", Boolean.class);
        if (!Boolean.TRUE.equals(needsBaseline)) {
            return;
        }
        List<String> problems = problems(expected(), Shape.read(jdbc), jdbc);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("The database has tables but no Flyway history, and its schema is not "
                    + "the V1 baseline, so it was not migrated (nothing was changed). Restore the right database or "
                    + "fix these first (docs/factory/deploy.md, first deploy):\n- " + String.join("\n- ", problems));
        }
        log.info("Database without Flyway history matches the V1 baseline; Flyway baselines it at version 1.");
    }

    static Shape expected() {
        try {
            return Shape.parse(new ClassPathResource(SHAPE_RESOURCE).getContentAsString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<String> problems(Shape expected, Shape actual, JdbcTemplate jdbc) {
        List<String> problems = new ArrayList<>();
        TreeSet<String> expectedTables = new TreeSet<>();
        expected.columns().values().forEach(c -> expectedTables.add(c.table()));
        TreeSet<String> missingTables = new TreeSet<>();
        for (Column want : expected.columns().values()) {
            Column have = actual.columns().get(want.table() + "." + want.name());
            boolean tableExists = actual.columns().values().stream().anyMatch(c -> c.table().equals(want.table()));
            if (!tableExists) {
                missingTables.add(want.table());
            } else if (have == null) {
                problems.add("missing column " + want.table() + "." + want.name() + " (" + want.type() + ")");
            } else if (!compatible(want.type(), have.type())) {
                problems.add(want.table() + "." + want.name() + " is " + have.type() + ", V1 has " + want.type());
            } else if (want.notNull() && !have.notNull()) {
                Integer nulls = jdbc.queryForObject("select count(*) from " + q(want.table()) + " where "
                        + q(want.name()) + " is null", Integer.class);
                if (nulls != null && nulls > 0) {
                    problems.add(want.table() + "." + want.name() + " has " + nulls + " null rows, V1 is not null");
                }
            } else if (!want.notNull() && have.notNull()) {
                log.warn("{}.{} is not null here, V1 allows null; the app always sets it, so this is kept.",
                        want.table(), want.name());
            }
        }
        missingTables.forEach(t -> problems.add("missing table " + t));
        for (Column have : actual.columns().values()) {
            if (expectedTables.contains(have.table())
                    && !expected.columns().containsKey(have.table() + "." + have.name())) {
                if (have.notNull() && !have.hasDefault()) {
                    problems.add("extra column " + have.table() + "." + have.name()
                            + " is not null without a default, so the app could not insert rows");
                } else {
                    log.warn("Extra legacy column {}.{} is ignored.", have.table(), have.name());
                }
            }
        }
        expected.enums().forEach((key, allowed) -> {
            String[] tc = key.split("\\.");
            if (!actual.columns().containsKey(key)) {
                return;
            }
            String in = String.join(",", allowed.stream().map(v -> "'" + v + "'").toList());
            Integer bad = jdbc.queryForObject("select count(*) from " + q(tc[0]) + " where " + q(tc[1])
                    + " is not null and " + q(tc[1]) + " not in (" + in + ")", Integer.class);
            if (bad != null && bad > 0) {
                problems.add(key + " has " + bad + " rows with a value outside " + allowed);
            }
        });
        return problems;
    }

    /** Same type, or a wider varchar, or text where V1 has a varchar. */
    private static boolean compatible(String want, String have) {
        if (want.equals(have)) {
            return true;
        }
        Matcher w = VARCHAR.matcher(want);
        if (!w.matches()) {
            return false;
        }
        Matcher h = VARCHAR.matcher(have);
        return have.equals("text") || (h.matches() && Integer.parseInt(h.group(1)) >= Integer.parseInt(w.group(1)));
    }

    /** Identifiers come from the shape file and pg_catalog, never from users; quoted anyway. */
    private static String q(String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }
}

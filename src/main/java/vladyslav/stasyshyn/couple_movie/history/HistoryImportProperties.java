package vladyslav.stasyshyn.couple_movie.history;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * F-04: limits of the Letterboxd and IMDb import, bound from {@code app.history-import}.
 *
 * @param maxFileSize        largest upload (a CSV or the export zip)
 * @param maxUnzippedSize    most bytes read out of a zip, all import files together (zip bomb guard)
 * @param maxRows            most data rows in one import, all files together
 * @param maxFuzzyLookups    most films looked up by fuzzy title search when the exact title finds nothing
 * @param maxCandidates      most catalogue films offered for one ambiguous row
 * @param previewTtl         how long a preview can be confirmed
 */
@ConfigurationProperties(prefix = "app.history-import")
public record HistoryImportProperties(@DefaultValue("5MB") DataSize maxFileSize,
                                      @DefaultValue("15MB") DataSize maxUnzippedSize,
                                      @DefaultValue("10000") int maxRows,
                                      @DefaultValue("150") int maxFuzzyLookups,
                                      @DefaultValue("5") int maxCandidates,
                                      @DefaultValue("24h") Duration previewTtl) {
}

package com.aitriage.ai;

import java.util.List;

public interface ReportReadingTextGenerator {

    GeneratedReading generate(String reportType, List<ReportItem> items, String conclusion, boolean strict);

    record GeneratedReading(String summary, String abnormalNotes, boolean critical) {
    }
}

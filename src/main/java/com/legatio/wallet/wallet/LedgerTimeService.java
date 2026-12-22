package com.legatio.wallet.wallet;

import com.legatio.wallet.common.error.ApiException;
import com.legatio.wallet.common.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

@Service
public class LedgerTimeService {

    public static final String X_CLOCK_HEADER = "X-Clock";
    public static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");

    private static final Pattern DAY_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final DateTimeFormatter STRICT_DAY_FORMATTER =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter UTC_MILLIS_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private final Clock clock;

    public LedgerTimeService(Clock clock) {
        this.clock = clock;
    }

    public Instant resolveWriteInstant(String xClockHeader) {
        if (xClockHeader == null) {
            return clock.instant().truncatedTo(ChronoUnit.MILLIS);
        }
        String trimmed = xClockHeader.trim();
        if (trimmed.isEmpty() || !trimmed.endsWith("Z")) {
            throw validationError("X-Clock header must be a valid ISO 8601 UTC instant");
        }
        try {
            return Instant.parse(trimmed).truncatedTo(ChronoUnit.MILLIS);
        } catch (DateTimeParseException ex) {
            throw validationError("X-Clock header must be a valid ISO 8601 UTC instant");
        }
    }

    public String dayOf(Instant instant) {
        return instant.atZone(IST_ZONE).toLocalDate().format(STRICT_DAY_FORMATTER);
    }

    public String resolveQueryDay(String dayParam) {
        if (dayParam == null) {
            return dayOf(clock.instant());
        }
        if (!DAY_PATTERN.matcher(dayParam).matches()) {
            throw validationError("day query parameter must be formatted as YYYY-MM-DD");
        }
        try {
            LocalDate.parse(dayParam, STRICT_DAY_FORMATTER);
            return dayParam;
        } catch (DateTimeParseException ex) {
            throw validationError("day query parameter must be a valid calendar date (YYYY-MM-DD)");
        }
    }

    public String formatUtcMillis(Instant instant) {
        return UTC_MILLIS_FORMATTER.format(instant);
    }

    private ApiException validationError(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, detail);
    }
}

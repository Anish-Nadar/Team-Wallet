package com.legatio.wallet.wallet;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;

import java.io.IOException;
import java.math.BigInteger;

public class StrictPaiseDeserializer extends JsonDeserializer<Long> {

    private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    @Override
    public Long deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
            throw InvalidFormatException.from(
                    parser,
                    "amount must be a whole integer number of paise",
                    parser.getText(),
                    Long.class
            );
        }
        BigInteger value = parser.getBigIntegerValue();
        if (value.compareTo(LONG_MIN) < 0 || value.compareTo(LONG_MAX) > 0) {
            throw InvalidFormatException.from(
                    parser,
                    "amount must be between 1 and 10000000",
                    value,
                    Long.class
            );
        }
        return value.longValueExact();
    }
}

package com.hm.schwab.datastructs.schwab;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonDeserialize(using = CustomQuoteResponseDeserializer.class)
public class QuoteResponse {
    @JsonProperty
    public Map<String, QuoteResponseObject> quotes;

    // Symbols/CUSIPs Schwab rejected; null when every requested symbol was valid
    @JsonProperty
    public QuoteError errors;

    @Override
    public String toString() {
        return "QuoteResponse{" +
                "quotes=" + quotes +
                ", errors=" + errors +
                '}';
    }

	public synchronized void merge(QuoteResponse nextbatch) {
		quotes.putAll(nextbatch.quotes);
		if (nextbatch.errors != null) {
			if (errors == null) {
				errors = new QuoteError();
			}
			errors.invalidCusips = concat(errors.invalidCusips, nextbatch.errors.invalidCusips);
			errors.invalidSSIDs = concat(errors.invalidSSIDs, nextbatch.errors.invalidSSIDs);
			errors.invalidSymbols = concat(errors.invalidSymbols, nextbatch.errors.invalidSymbols);
		}
	}

	private static <T> List<T> concat(List<T> a, List<T> b) {
		if (a == null) {
			return b;
		}
		if (b == null) {
			return a;
		}
		List<T> merged = new ArrayList<>(a);
		merged.addAll(b);
		return merged;
	}
}
package com.hm.schwab.util;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public class TimeUtils {
	public static String getTimeFormat(LocalDateTime ldt) {
        // Interpret input as system-local time and convert to UTC; the API expects a 'Z' (UTC) timestamp
        return getTimeFormat(ldt.atZone(ZoneId.systemDefault()).toInstant());
    }

    public static String getTimeFormat(Instant time) {
        ZonedDateTime zonedDateTime = time.atZone(ZoneOffset.UTC);

        // Define the desired format
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

        // Format the ZonedDateTime to the desired format
        String zdt = zonedDateTime.format(formatter) + "Z";
        try {
			return URLEncoder.encode(zdt, "UTF-8");
		} catch (UnsupportedEncodingException e) {
			e.printStackTrace();
		}
        return null; //should never get here
	}

    public static long toEpochMillis(LocalDateTime localDateTime) {
        return localDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}

package com.hm.schwab.util;

import java.util.Set;

public class StringUtils {
	public static void addStringsToSet(String commaseplist, Set<String> strset) {
        if(commaseplist == null) {
        	return;
        }
        String[] strarr = commaseplist.split(",");
        for(String str : strarr) {
        	String trimmed = str.trim();
        	if(!trimmed.isEmpty()) {
        		strset.add(trimmed);
        	}
        }
	}
}

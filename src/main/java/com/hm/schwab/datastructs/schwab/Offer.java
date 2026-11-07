package com.hm.schwab.datastructs.schwab;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class Offer {
    @JsonProperty("level2Permissions")
    public boolean level2Permissions;

    @JsonProperty("mktDataPermission")
    public String mktDataPermission;
}
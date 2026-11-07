package com.hm.schwab.datastructs.schwab;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.hm.schwab.util.SchwabDates;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TransactionInstrument {
    @JsonProperty("assetType")
    public String assetType;

    @JsonProperty("cusip")
    public String cusip;

    @JsonProperty("symbol")
    public String symbol;

    @JsonProperty("description")
    public String description;

    @JsonProperty("instrumentId")
    public long instrumentId;

    @JsonProperty("netChange")
    public double netChange;

    @JsonProperty("type")
    public String type;

    // Additional fields for specific instrument types
    @JsonProperty("maturityDate")
    @JsonDeserialize(using = SchwabDates.LocalDateDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDate maturityDate;

    @JsonProperty("factor")
    public double factor;

    @JsonProperty("multiplier")
    public double multiplier;

    @JsonProperty("variableRate")
    public double variableRate;

    @JsonProperty("baseCurrency")
    public Currency baseCurrency;

    @JsonProperty("counterCurrency")
    public Currency counterCurrency;

    @JsonProperty("activeContract")
    public boolean activeContract;

    @JsonProperty("expirationDate")
    @JsonDeserialize(using = SchwabDates.LocalDateDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDate expirationDate;

    @JsonProperty("lastTradingDate")
    @JsonDeserialize(using = SchwabDates.LocalDateDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDate lastTradingDate;

    @JsonProperty("firstNoticeDate")
    @JsonDeserialize(using = SchwabDates.LocalDateDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDate firstNoticeDate;

    @JsonProperty("fundFamilyName")
    public String fundFamilyName;

    @JsonProperty("fundFamilySymbol")
    public String fundFamilySymbol;

    @JsonProperty("fundGroup")
    public String fundGroup;

    @JsonProperty("exchangeCutoffTime")
    @JsonDeserialize(using = SchwabDates.LocalDateTimeDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDateTime exchangeCutoffTime;

    @JsonProperty("purchaseCutoffTime")
    @JsonDeserialize(using = SchwabDates.LocalDateTimeDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDateTime purchaseCutoffTime;

    @JsonProperty("redemptionCutoffTime")
    @JsonDeserialize(using = SchwabDates.LocalDateTimeDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDateTime redemptionCutoffTime;

    @JsonProperty("optionDeliverables")
    public List<TransactionAPIOptionDeliverable> optionDeliverables;

    @JsonProperty("optionPremiumMultiplier")
    public int optionPremiumMultiplier;

    @JsonProperty("putCall")
    public String putCall;

    @JsonProperty("strikePrice")
    public double strikePrice;

    @JsonProperty("underlyingSymbol")
    public String underlyingSymbol;

    @JsonProperty("underlyingCusip")
    public String underlyingCusip;

    @JsonProperty("deliverable")
    public Object deliverable;
}
package com.hm.schwab.datastructs.schwab;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.hm.schwab.datastructs.schwab.Enums.ActivityType;
import com.hm.schwab.datastructs.schwab.Enums.Status;
import com.hm.schwab.datastructs.schwab.Enums.SubAccount;
import com.hm.schwab.datastructs.schwab.Enums.TransactionType;
import com.hm.schwab.util.SchwabDates;

@JsonIgnoreProperties(ignoreUnknown = true)
public class Transaction {
    @JsonProperty("activityId")
    public long activityId;

    @JsonProperty("time")
    @JsonDeserialize(using = SchwabDates.LocalDateTimeDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDateTime time;

    @JsonProperty("user")
    public UserDetails user;

    @JsonProperty("description")
    public String description;

    @JsonProperty("accountNumber")
    public String accountNumber;

    @JsonProperty("type")
    public TransactionType type;

    @JsonProperty("status")
    public Status status;

    @JsonProperty("subAccount")
    public SubAccount subAccount;

    @JsonProperty("tradeDate")
    @JsonDeserialize(using = SchwabDates.LocalDateTimeDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDateTime tradeDate;

    @JsonProperty("settlementDate")
    @JsonDeserialize(using = SchwabDates.LocalDateTimeDeserializer.class)
    @JsonSerialize(using = ToStringSerializer.class)
    public LocalDateTime settlementDate;

    @JsonProperty("positionId")
    public long positionId;

    @JsonProperty("orderId")
    public long orderId;

    @JsonProperty("netAmount")
    public double netAmount;

    @JsonProperty("activityType")
    public ActivityType activityType;

    @JsonProperty("transferItems")
    public List<TransferItem> transferItems;
}
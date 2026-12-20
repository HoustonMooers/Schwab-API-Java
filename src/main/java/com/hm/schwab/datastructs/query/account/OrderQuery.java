package com.hm.schwab.datastructs.query.account;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import com.hm.schwab.util.TimeUtils;

public class OrderQuery {
	private String accountNumber;
	private int maxResults;
	private LocalDateTime fromEnteredTime;
	private LocalDateTime toEnteredTime;
	private Instant fromInstant;
	private Instant toInstant;
	private OrderType ordertype;

	public OrderQuery(LocalDateTime fromEnteredTime, LocalDateTime toEnteredTime) {
		this.fromEnteredTime = fromEnteredTime;
		this.toEnteredTime = toEnteredTime;
	}

	/** Builds a range with unambiguous bounds, including during a local clock change. */
	public static OrderQuery forEnteredTimeRange(Instant from, Instant to) {
		ZoneId zone = ZoneId.systemDefault();
		OrderQuery query = new OrderQuery(LocalDateTime.ofInstant(from, zone), LocalDateTime.ofInstant(to, zone));
		query.fromInstant = from;
		query.toInstant = to;
		return query;
	}

	public String getAccountNumber() {
		return accountNumber;
	}

	public void setAccountNumber(String accountNumber) {
		this.accountNumber = accountNumber;
	}

	public int getMaxResults() {
		return maxResults;
	}

	public void setMaxResults(int maxResults) {
		this.maxResults = maxResults;
	}

	public LocalDateTime getFromEnteredTime() {
		return fromEnteredTime;
	}

	public void setFromEnteredTime(LocalDateTime fromEnteredTime) {
		this.fromEnteredTime = fromEnteredTime;
		fromInstant = null;
	}

	public LocalDateTime getToEnteredTime() {
		return toEnteredTime;
	}

	public void setToEnteredTime(LocalDateTime toEnteredTime) {
		this.toEnteredTime = toEnteredTime;
		toInstant = null;
	}

	public Instant getFromEnteredInstant() {
		return fromInstant == null ? fromEnteredTime.atZone(ZoneId.systemDefault()).toInstant() : fromInstant;
	}

	public Instant getToEnteredInstant() {
		return toInstant == null ? toEnteredTime.atZone(ZoneId.systemDefault()).toInstant() : toInstant;
	}

	public OrderType getOrdertype() {
		return ordertype;
	}

	public void setOrdertype(OrderType ordertype) {
		this.ordertype = ordertype;
	}

	public String getURI(String baseurl) {
		return getURI(baseurl, accountNumber);
	}

	// accounthash replaces the account set on this query (null queries all linked accounts); nothing is stored
	public String getURI(String baseurl, String accounthash) {
		StringBuilder sb = new StringBuilder(baseurl);
		if(accounthash != null) {
			sb.append(accounthash);
			sb.append('/');
		}
		else {
			//URL is inconsistent here...why not just /trader/v1/accounts/orders?
			sb = new StringBuilder("https://api.schwabapi.com/trader/v1/");
		}
		sb.append("orders");
		boolean prepandamp = false;
		if(maxResults != 0) {
			if(!prepandamp) {
				sb.append('?');
				prepandamp = true;
			}
			else {
				sb.append('&');
			}
			sb.append("maxResults=");
			sb.append(maxResults);
		}

		if(!prepandamp) {
			sb.append('?');
			prepandamp = true;
		}
		else {
			sb.append('&');
		}
		sb.append("fromEnteredTime=");
		sb.append(TimeUtils.getTimeFormat(getFromEnteredInstant()));

		sb.append("&toEnteredTime=");
		sb.append(TimeUtils.getTimeFormat(getToEnteredInstant()));

		if(ordertype != null) {
			sb.append("&status=");
			sb.append(ordertype.name());
		}
		return sb.toString();
	}
}

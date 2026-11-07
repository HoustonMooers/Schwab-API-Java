package com.hm.schwab.datastructs.query.account;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import com.hm.schwab.util.TimeUtils;

public class TransactionQuery {
	private String accountNumber;
	private LocalDateTime startDate;
	private LocalDateTime endDate;
	private String symbol;
	private TransactionType ordertype;

	public TransactionQuery() {
	}

	public TransactionQuery(TransactionQuery other) {
		this.accountNumber = other.accountNumber;
		this.startDate = other.startDate;
		this.endDate = other.endDate;
		this.symbol = other.symbol;
		this.ordertype = other.ordertype;
	}

	public String getAccountNumber() {
		return accountNumber;
	}

	public void setAccountNumber(String accountNumber) {
		this.accountNumber = accountNumber;
	}

	public LocalDateTime getStartDate() {
		return startDate;
	}

	public void setStartDate(LocalDateTime startDate) {
		this.startDate = startDate;
	}

	public LocalDateTime getEndDate() {
		return endDate;
	}

	public void setEndDate(LocalDateTime endDate) {
		this.endDate = endDate;
	}

	public String getSymbol() {
		return symbol;
	}

	public void setSymbol(String symbol) {
		this.symbol = symbol;
	}

	public TransactionType getOrdertype() {
		return ordertype;
	}

	public void setOrdertype(TransactionType ordertype) {
		this.ordertype = ordertype;
	}

	/**
	 * @deprecated mutates this query, so reusing it for another account silently keeps the first one.
	 * Pass the account to {@link #getURI(String, String)} instead.
	 */
	@Deprecated
	public void populateAccountIfNeeded(String optionalaccount) {
		if(accountNumber == null) {
			accountNumber = optionalaccount;
		}
	}

	public String getURI(String baseurl) {
		return getURI(baseurl, null);
	}

	// The account set on this query takes precedence over defaultaccount; neither is stored
	public String getURI(String baseurl, String defaultaccount) {
		StringBuilder sb = new StringBuilder(baseurl);
		sb.append(AccountQueries.requireAccount(accountNumber, defaultaccount));
		sb.append("/transactions?");

		sb.append("startDate=");
		sb.append(TimeUtils.getTimeFormat(startDate));

		sb.append("&endDate=");
		sb.append(TimeUtils.getTimeFormat(endDate));

		if(symbol != null) {
			sb.append("&symbol=");
			sb.append(URLEncoder.encode(symbol.trim(), StandardCharsets.UTF_8));
		}

		if(ordertype != null) {
			sb.append("&types=");
			sb.append(ordertype.name());
		}
		return sb.toString();
	}
}

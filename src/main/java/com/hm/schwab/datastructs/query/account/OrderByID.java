package com.hm.schwab.datastructs.query.account;

public class OrderByID {
	//hashed account name
	private String accountnumber;
	private long orderid;

	public OrderByID(long orderid) {
		this.orderid = orderid;
	}

	public OrderByID(String accountnumber, long orderid) {
		this.accountnumber = accountnumber;
		this.orderid = orderid;
	}

	public String getAccountnumber() {
		return accountnumber;
	}

	public long getOrderid() {
		return orderid;
	}

	/**
	 * @deprecated mutates this query, so reusing it for another account silently keeps the first one.
	 * Pass the account to {@link #getURI(String, String)} instead.
	 */
	@Deprecated
	public void populateAccountIfNeeded(String optionalaccount) {
		if(accountnumber == null) {
			accountnumber = optionalaccount;
		}
	}

	public String getURI(String baseurl) {
		return getURI(baseurl, null);
	}

	// The account set on this query takes precedence over defaultaccount; neither is stored
	public String getURI(String baseurl, String defaultaccount) {
		StringBuilder sb = new StringBuilder(baseurl);
		sb.append(AccountQueries.requireAccount(accountnumber, defaultaccount));
		sb.append("/orders/");
		sb.append(orderid);
		return sb.toString();
	}
}

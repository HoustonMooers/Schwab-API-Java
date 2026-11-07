package com.hm.schwab.datastructs.query.account;

public class TransactionByID {
	//hashed account name
	private String accountnumber;
	private long transactionid;

	public TransactionByID(long transactionid) {
		this.transactionid = transactionid;
	}

	public TransactionByID(String accountnumber, long transactionid) {
		this.accountnumber = accountnumber;
		this.transactionid = transactionid;
	}

	public String getAccountnumber() {
		return accountnumber;
	}

	public long getTransactionID() {
		return transactionid;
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
		sb.append("/transactions/");
		sb.append(transactionid);
		return sb.toString();
	}
}

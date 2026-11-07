package com.hm.schwab.datastructs.query.account;

final class AccountQueries {
	private AccountQueries() { }

	static String requireAccount(String queryaccount, String defaultaccount) {
		String account = queryaccount != null ? queryaccount : defaultaccount;
		if (account == null || account.isBlank()) {
			throw new IllegalArgumentException("No account number was given for this request");
		}
		return account;
	}
}

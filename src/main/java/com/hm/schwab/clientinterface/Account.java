package com.hm.schwab.clientinterface;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hm.schwab.datastructs.query.account.OrderByID;
import com.hm.schwab.datastructs.query.account.OrderQuery;
import com.hm.schwab.datastructs.query.account.TransactionByID;
import com.hm.schwab.datastructs.query.account.TransactionQuery;
import com.hm.schwab.datastructs.schwab.AccountNumberHash;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.datastructs.schwab.OrderRequest;
import com.hm.schwab.datastructs.schwab.Transaction;
import com.hm.schwab.datastructs.schwab.UserPreference;
import com.hm.schwab.util.Mappers;

public class Account {
    public static String baseurl = "https://api.schwabapi.com/trader/v1/accounts/";
    private static Connection connection = Connection.getConnection();
    private static final ObjectMapper objectMapper = Mappers.newMapper();

    public static List<AccountNumberHash> getAccountNumbers(String token) throws IOException, InterruptedException {
        HttpResponse<String> response = connection.getRequest(baseurl + "accountNumbers", Connection.getHeaders(token));
        connection.checkResponseCode(response);
        try {
            return objectMapper.readValue(response.body(), new TypeReference<List<AccountNumberHash>>() {});
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse AccountNumbers response", e);
        }
    }

    public static List<com.hm.schwab.datastructs.schwab.Account> getAccountPositions(String token) throws IOException, InterruptedException {
        HttpResponse<String> response = connection.getRequest(baseurl + "?fields=positions", Connection.getHeaders(token));
        connection.checkResponseCode(response);
        try {
            return objectMapper.readValue(response.body(), new TypeReference<List<com.hm.schwab.datastructs.schwab.Account>>() {});
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse AccountPositions response", e);
        }
    }

    public static List<Order> getOrders(OrderQuery orderquery, String token) throws IOException, InterruptedException {
        return getOrders(orderquery, orderquery.getAccountNumber(), token);
    }

    // accounthash overrides the query's account; null requests orders for all linked accounts
    public static List<Order> getOrders(OrderQuery orderquery, String accounthash, String token) throws IOException, InterruptedException {
        HttpResponse<String> response = connection.getRequest(orderquery.getURI(baseurl, accounthash), Connection.getHeaders(token));
        connection.checkResponseCode(response);
        try {
            return objectMapper.readValue(response.body(), new TypeReference<List<Order>>() {});
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Orders response", e);
        }
    }

    public static Order getOrder(OrderByID orderid, String optionalaccount, String token) throws IOException, InterruptedException {
        HttpResponse<String> response = connection.getRequest(orderid.getURI(baseurl, optionalaccount), Connection.getHeaders(token));
        connection.checkResponseCode(response);
        try {
            return objectMapper.readValue(response.body(), new TypeReference<Order>() {});
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Order response", e);
        }
    }

    public static void cancelOrder(OrderByID orderid, String optionalaccount, String token) throws IOException, InterruptedException {
        HttpResponse<String> response = connection.deleteRequest(orderid.getURI(baseurl, optionalaccount), token);
        connection.checkResponseCode(response);
    }

    public static void submitOrder(Order order, String accountnumber, String token) throws IOException, InterruptedException {
        String body;
        try {
            body = objectMapper.writeValueAsString(order);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize Order", e);
        }
        HttpResponse<String> response = connection.postRequest(order.getURI(baseurl, accountnumber), token, body);
        connection.checkResponseCode(response);
    }
    
    public static void replaceOrder(OrderRequest orderrequest, String accountnumber, String token) throws IOException, InterruptedException {
        String body;
        try {
            body = objectMapper.writeValueAsString(orderrequest);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize Order", e);
        }
        HttpResponse<String> response = connection.putRequest(orderrequest.getURIByOrder(baseurl, accountnumber), token, body);
        connection.checkResponseCode(response);
    }

    public static List<Transaction> getTransactions(TransactionQuery transactionquery, String accountnumber, String token) throws IOException, InterruptedException {
        HttpResponse<String> response = connection.getRequest(transactionquery.getURI(baseurl, accountnumber), Connection.getHeaders(token));
        connection.checkResponseCode(response);
        try {
            return objectMapper.readValue(response.body(), new TypeReference<List<Transaction>>() {});
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Transactions response", e);
        }
    }

    public static Transaction getTransaction(TransactionByID transactionid, String optionalaccount, String token) throws IOException, InterruptedException {
        HttpResponse<String> response = connection.getRequest(transactionid.getURI(baseurl, optionalaccount), Connection.getHeaders(token));
        connection.checkResponseCode(response);
        JsonNode root;
        try {
            root = objectMapper.readTree(response.body());
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Transaction response", e);
        }
        // Schwab returns a single-element array for this endpoint; accept a bare object too
        JsonNode node = root.isArray() ? root.path(0) : root;
        if (node.isMissingNode() || node.isNull()) {
            throw new IOException("Transaction " + transactionid.getTransactionID() + " was not found");
        }
        try {
            return objectMapper.treeToValue(node, Transaction.class);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Transaction response", e);
        }
    }

    public static UserPreference getUserPreferences(String token) throws IOException, InterruptedException {
        HttpResponse<String> response = connection.getRequest("https://api.schwabapi.com/trader/v1/userPreference", Connection.getHeaders(token));
        connection.checkResponseCode(response);
        try {
            return objectMapper.readValue(response.body(), UserPreference.class);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse UserPreference response", e);
        }
    }
}

package com.downstocks.trading;

/**
 * What the client sends to place an order.
 *
 * @param stopLoss optional stop to place automatically after the entry fills (0 = none)
 * @param target optional target to place automatically after the entry fills (0 = none)
 * @param setup optional journal fields for bracket entries
 */
public record OrderRequest(
    String instrumentKey,
    Side side,
    Product product,
    OrderType orderType,
    int qty,
    double price,
    double triggerPrice,
    boolean amo,
    double stopLoss,
    double target,
    String setup,
    String plan) {}

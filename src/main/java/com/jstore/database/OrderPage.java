package com.jstore.database;

import com.jstore.model.Order;

import java.util.List;

public record OrderPage(List<Order> orders, int total) {
}

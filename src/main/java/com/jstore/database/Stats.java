package com.jstore.database;

public record Stats(int total, int pending, int approved, int rejected, int failed, int delivered, double revenue) {
}

package com.jstore.model;

public enum OrderKind {
    /** A normal product purchase. */
    PURCHASE,
    /** A wallet top-up (approval credits the wallet instead of running commands). */
    TOPUP
}

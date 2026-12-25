package com.aitriage.integration;

public interface RealNameVerifier {
    boolean verify(String name, String idCard, String phone);
}

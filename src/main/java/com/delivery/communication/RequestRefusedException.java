package com.delivery.communication;

/** Ожидаемый отказ по бизнес-правилу, передаётся как ACL REFUSE. */
public class RequestRefusedException extends RuntimeException {
    public RequestRefusedException(String reason) { super(reason); }
}

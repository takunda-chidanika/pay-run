package com.payrun.api.engine;

/** @param handled payments this run took from the queue, whatever their outcome */
public record BatchResult(long handled) {
}

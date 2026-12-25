package com.payrun.api.engine;

/** @param handled payments this run took from the queue, whatever their outcome. Workers stopped by an
 *                error or a shutdown are not counted. */
public record BatchResult(long handled) {
}

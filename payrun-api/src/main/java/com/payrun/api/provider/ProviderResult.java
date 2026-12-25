package com.payrun.api.provider;

/** What one call proved. Sealed, so the compiler makes every caller handle all four. */
public sealed interface ProviderResult {

    record Paid() implements ProviderResult {
    }

    /** Definitely not paid. */
    record Declined(String reason) implements ProviderResult {
    }

    /** This call was refused. It says nothing about earlier calls with the same key. */
    record Busy() implements ProviderResult {
    }

    /** The provider may or may not have paid. */
    record Unknown(String reason) implements ProviderResult {
    }
}

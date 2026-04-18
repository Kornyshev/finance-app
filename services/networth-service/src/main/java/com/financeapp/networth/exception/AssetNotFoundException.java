package com.financeapp.networth.exception;

/**
 * Исключение: актив не найден.
 */
public class AssetNotFoundException extends RuntimeException {

    public AssetNotFoundException(Long assetId) {
        super("Актив с id " + assetId + " не найден");
    }
}

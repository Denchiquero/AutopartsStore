package ru.mirea.autopartsstore.finder.dto;

import java.math.BigDecimal;

/** A product from our store with its current price and stock. */
public record FoundPart(Long localPartId, String brand, String number, String title,
                        BigDecimal price, int stockQuantity) { }

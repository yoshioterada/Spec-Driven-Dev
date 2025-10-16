package com.skishop.platform.product.application.model;

import com.skishop.platform.product.domain.model.PublishStatus;
import java.math.BigDecimal;
import java.util.Optional;

public record ProductPatch(
        Optional<String> name,
        Optional<String> description,
        Optional<String> shortDescription,
        Optional<PublishStatus> publishStatus,
        Optional<Boolean> active,
        Optional<Boolean> featured,
        Optional<Boolean> discontinued,
        Optional<String> material,
        Optional<String> skiType,
        Optional<String> difficultyLevel,
        Optional<String> length,
        Optional<String> width,
        Optional<String> weight,
        Optional<String> radius,
        Optional<String> flex,
        Optional<BigDecimal> basePrice,
        Optional<BigDecimal> salePrice,
        Optional<BigDecimal> costPrice) {
    public ProductPatch {
        name = name == null ? Optional.empty() : name;
        description = description == null ? Optional.empty() : description;
        shortDescription = shortDescription == null ? Optional.empty() : shortDescription;
        publishStatus = publishStatus == null ? Optional.empty() : publishStatus;
        active = active == null ? Optional.empty() : active;
        featured = featured == null ? Optional.empty() : featured;
        discontinued = discontinued == null ? Optional.empty() : discontinued;
        material = material == null ? Optional.empty() : material;
        skiType = skiType == null ? Optional.empty() : skiType;
        difficultyLevel = difficultyLevel == null ? Optional.empty() : difficultyLevel;
        length = length == null ? Optional.empty() : length;
        width = width == null ? Optional.empty() : width;
        weight = weight == null ? Optional.empty() : weight;
        radius = radius == null ? Optional.empty() : radius;
        flex = flex == null ? Optional.empty() : flex;
        basePrice = basePrice == null ? Optional.empty() : basePrice;
        salePrice = salePrice == null ? Optional.empty() : salePrice;
        costPrice = costPrice == null ? Optional.empty() : costPrice;
    }
}

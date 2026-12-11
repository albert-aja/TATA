package com.pms.item;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface UomRepository extends JpaRepository<Uom, String> {
}

interface UomConversionRepository extends JpaRepository<UomConversion, UUID> {
    Optional<UomConversion> findByItemIdAndFromUomAndToUom(UUID itemId, String fromUom, String toUom);
    Optional<UomConversion> findByItemIdIsNullAndFromUomAndToUom(String fromUom, String toUom);
    List<UomConversion> findAllByItemIdIsNullOrderByFromUomAscToUomAsc();
    List<UomConversion> findAllByItemIdOrderByFromUomAscToUomAsc(UUID itemId);
}

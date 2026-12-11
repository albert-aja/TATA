package com.pms.item;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "item", name = "uom")
@Getter
@Setter
class Uom {
    @Id @Column(length = 10) private String code;
    @Column(nullable = false, length = 60) private String name;
    @Column(nullable = false, length = 10) private String dimension;
}

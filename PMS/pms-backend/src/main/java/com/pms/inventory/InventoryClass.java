package com.pms.inventory;

/** What kind of stock this is; moving between classes is a posting, never an edit. */
public enum InventoryClass { RAW, WIP, FG, REJECTED, SCRAP, PACKAGING, IN_TRANSIT_OUT }

package com.pms.inventory;

import java.util.UUID;

/** Strategy for generating and validating pallet codes. */
interface PalletCodeStrategy {

    PalletCodeMode mode();

    String nextCode(UUID factoryId);

    boolean isValid(String code);
}

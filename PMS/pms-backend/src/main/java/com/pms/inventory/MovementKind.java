package com.pms.inventory;

/**
 * Why stock moved. {@link #direction()} fixes the allowed sign of the quantity.
 */
public enum MovementKind {
    ADJUST_IN(Direction.IN), ADJUST_OUT(Direction.OUT),
    RECEIPT(Direction.IN), PUTAWAY(Direction.EITHER), TRANSFER_OUT(Direction.OUT), TRANSFER_IN(Direction.IN),
    ISSUE_TO_WO(Direction.OUT), RETURN_FROM_WO(Direction.IN), CONSUME(Direction.OUT), OUTPUT(Direction.IN),
    SCRAP(Direction.OUT), REJECT(Direction.EITHER), COUNT_ADJUST(Direction.EITHER), DISPATCH_OUT(Direction.OUT),
    DISPATCH_CONFIRM(Direction.EITHER), RETURN_TO_SUPPLIER(Direction.OUT);

    public enum Direction { IN, OUT, EITHER }

    private final Direction direction;

    MovementKind(Direction direction) {
        this.direction = direction;
    }

    public Direction direction() {
        return direction;
    }
}

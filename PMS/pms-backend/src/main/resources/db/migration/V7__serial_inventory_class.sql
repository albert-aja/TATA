-- A serial unit lives in exactly one inventory class; removals must name the class it was received into.
alter table inv.serial_unit add column inventory_class varchar(15);
update inv.serial_unit u set inventory_class = coalesce(
    (select l.inventory_class from inv.stock_ledger_serial ls join inv.stock_ledger l on l.id = ls.ledger_id
      where ls.serial_unit_id = u.id order by l.occurred_at desc, l.id desc limit 1), 'RAW');
alter table inv.serial_unit alter column inventory_class set not null;
alter table inv.serial_unit add constraint ck_serial_class
    check (inventory_class in ('RAW','WIP','FG','REJECTED','SCRAP','PACKAGING','IN_TRANSIT_OUT'));

-- Phase 2c-2 follow-up (B4c / H-1): decouple pallet code generation from hardcoded GS1 sample prefix.
-- Keeps previously issued 18-digit SSCC pallet codes valid while allowing INTERNAL codes up to 30 chars.

alter table inv.pallet alter column code type varchar(30);
alter table inv.label_print_log alter column format type varchar(20);

create sequence if not exists inv.pallet_internal_seq start 1;

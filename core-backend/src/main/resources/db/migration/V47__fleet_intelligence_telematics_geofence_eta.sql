-- V47: Fleet Intelligence & Telematics Suite (Q.12)
-- Dedicated in-vehicle telematics hardware, automated customer ETA notifications,
-- dynamic geofencing & breach logging, route optimization, and predictive fleet maintenance.

CREATE TABLE vehicle_telematics_device (
    id UUID PRIMARY KEY,
    vehicle_id UUID NOT NULL UNIQUE REFERENCES vehicle(id) ON DELETE CASCADE,
    device_imei VARCHAR(40) NOT NULL UNIQUE,
    hardware_model VARCHAR(100) NOT NULL,
    sim_iccid VARCHAR(40),
    firmware_version VARCHAR(40),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    ignition_on BOOLEAN NOT NULL DEFAULT FALSE,
    engine_rpm INTEGER DEFAULT 0,
    coolant_temp_c DOUBLE PRECISION,
    battery_voltage DOUBLE PRECISION,
    fuel_level_pct DOUBLE PRECISION,
    odometer_km INTEGER DEFAULT 0,
    last_latitude DOUBLE PRECISION,
    last_longitude DOUBLE PRECISION,
    last_speed_kmh DOUBLE PRECISION DEFAULT 0,
    active_dtc_codes VARCHAR(255),
    last_heartbeat_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by VARCHAR(100),
    updated_by VARCHAR(100),
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE telematics_telemetry_log (
    id UUID PRIMARY KEY,
    device_id UUID NOT NULL REFERENCES vehicle_telematics_device(id) ON DELETE CASCADE,
    vehicle_id UUID NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    speed_kmh DOUBLE PRECISION NOT NULL DEFAULT 0,
    ignition_on BOOLEAN NOT NULL DEFAULT FALSE,
    engine_rpm INTEGER DEFAULT 0,
    coolant_temp_c DOUBLE PRECISION,
    battery_voltage DOUBLE PRECISION,
    fuel_level_pct DOUBLE PRECISION,
    odometer_km INTEGER,
    dtc_fault_codes VARCHAR(255),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by VARCHAR(100),
    updated_by VARCHAR(100),
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_telematics_log_vehicle_recorded ON telematics_telemetry_log(vehicle_id, recorded_at DESC);

CREATE TABLE fleet_geofence_zone (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    zone_type VARCHAR(40) NOT NULL DEFAULT 'DELIVERY_HUB',
    center_lat DOUBLE PRECISION NOT NULL,
    center_lng DOUBLE PRECISION NOT NULL,
    radius_meters DOUBLE PRECISION NOT NULL DEFAULT 500,
    speed_limit_kmh DOUBLE PRECISION,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    alert_on_enter BOOLEAN NOT NULL DEFAULT TRUE,
    alert_on_exit BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by VARCHAR(100),
    updated_by VARCHAR(100),
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE geofence_breach_event (
    id UUID PRIMARY KEY,
    geofence_id UUID NOT NULL REFERENCES fleet_geofence_zone(id) ON DELETE CASCADE,
    vehicle_id UUID NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
    event_type VARCHAR(40) NOT NULL,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    speed_kmh DOUBLE PRECISION DEFAULT 0,
    distance_from_center_m DOUBLE PRECISION NOT NULL,
    acknowledged BOOLEAN NOT NULL DEFAULT FALSE,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by VARCHAR(100),
    updated_by VARCHAR(100),
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_geofence_breach_occurred ON geofence_breach_event(occurred_at DESC);

CREATE TABLE customer_eta_notification (
    id UUID PRIMARY KEY,
    vehicle_id UUID NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
    delivery_order_number VARCHAR(60) NOT NULL,
    customer_name VARCHAR(120) NOT NULL,
    customer_phone VARCHAR(40) NOT NULL,
    destination_lat DOUBLE PRECISION NOT NULL,
    destination_lng DOUBLE PRECISION NOT NULL,
    distance_remaining_km DOUBLE PRECISION DEFAULT 0,
    estimated_minutes INTEGER DEFAULT 0,
    eta_timestamp TIMESTAMPTZ,
    trigger_threshold_min INTEGER NOT NULL DEFAULT 15,
    status VARCHAR(30) NOT NULL DEFAULT 'SCHEDULED',
    channel VARCHAR(30) NOT NULL DEFAULT 'WHATSAPP',
    message_preview TEXT,
    sent_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by VARCHAR(100),
    updated_by VARCHAR(100),
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_customer_eta_vehicle_status ON customer_eta_notification(vehicle_id, status);

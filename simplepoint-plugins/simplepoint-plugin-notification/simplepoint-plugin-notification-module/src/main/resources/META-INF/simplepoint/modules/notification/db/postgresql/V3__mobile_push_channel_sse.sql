-- PostgreSQL migration extending mobile push device channels with first-class SSE real-time streams.

alter table simpoint_notification_mobile_devices
    drop constraint if exists simpoint_notification_mobile_devices_push_channel_check;

alter table simpoint_notification_mobile_devices
    add constraint simpoint_notification_mobile_devices_push_channel_check
    check (push_channel in ('APNS','FCM','HMS','XIAOMI','OPPO','VIVO','HONOR','SSE'));

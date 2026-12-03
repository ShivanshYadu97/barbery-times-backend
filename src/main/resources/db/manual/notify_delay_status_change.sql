-- Run this once against the same PostgreSQL database used by the app.
-- The existing trg_delay_status_change trigger calls this function.
CREATE OR REPLACE FUNCTION public.notify_delay_status_change()
RETURNS trigger
LANGUAGE plpgsql
AS $function$
BEGIN
    PERFORM pg_notify(
        'delay_status_channel',
        json_build_object(
            'shopId', NEW.shop_id,
            'barberId', NEW.barber_id,
            'delayStatus', NEW.delay_status,
            'triggerStartTime', NEW.trigger_start_time,
            'triggerEndTime', NEW.trigger_end_time
        )::text
    );

    RETURN NEW;
END;
$function$;

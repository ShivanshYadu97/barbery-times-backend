-- Run once against the same PostgreSQL database used by the application.
-- Notifications are delivered to the listener after the transaction commits.
CREATE OR REPLACE FUNCTION public.notify_current_queue_ewt_change()
RETURNS trigger
LANGUAGE plpgsql
AS $function$
DECLARE
    affected_shop_id bigint;
    affected_barber_id bigint;
BEGIN
    IF TG_OP = 'DELETE' THEN
        affected_shop_id := OLD.shop_id;
        affected_barber_id := OLD.barber_id;
    ELSE
        affected_shop_id := NEW.shop_id;
        affected_barber_id := NEW.barber_id;
    END IF;

    IF affected_barber_id IS NOT NULL THEN
        PERFORM pg_notify(
            'queue_ewt_channel',
            json_build_object(
                'shopId', affected_shop_id,
                'barberId', affected_barber_id
            )::text
        );
    END IF;

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS trg_current_queue_ewt_insert ON public.current_queue;
CREATE TRIGGER trg_current_queue_ewt_insert
AFTER INSERT ON public.current_queue
FOR EACH ROW
EXECUTE FUNCTION public.notify_current_queue_ewt_change();

DROP TRIGGER IF EXISTS trg_current_queue_ewt_delete ON public.current_queue;
CREATE TRIGGER trg_current_queue_ewt_delete
AFTER DELETE ON public.current_queue
FOR EACH ROW
EXECUTE FUNCTION public.notify_current_queue_ewt_change();

DROP TRIGGER IF EXISTS trg_current_queue_ewt_update ON public.current_queue;
CREATE TRIGGER trg_current_queue_ewt_update
AFTER UPDATE OF service_started_at, queue_position, total_duration_minutes, status
ON public.current_queue
FOR EACH ROW
WHEN (
    OLD.service_started_at IS DISTINCT FROM NEW.service_started_at
    OR OLD.queue_position IS DISTINCT FROM NEW.queue_position
    OR OLD.total_duration_minutes IS DISTINCT FROM NEW.total_duration_minutes
    OR OLD.status IS DISTINCT FROM NEW.status
)
EXECUTE FUNCTION public.notify_current_queue_ewt_change();

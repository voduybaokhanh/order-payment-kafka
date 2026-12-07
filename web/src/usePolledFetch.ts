import { useCallback, useEffect, useRef, useState } from "react";

export const POLL_MS = 2000;

interface State<T> {
  data?: T;
  error?: Error;
  loading: boolean;
}

/**
 * Fetches on mount / when `deps` change, then re-fetches every POLL_MS
 * while `shouldPoll(data)` is true. Stale responses are dropped.
 */
export function usePolledFetch<T>(
  fetcher: () => Promise<T>,
  shouldPoll: (data: T) => boolean,
  deps: unknown[],
): State<T> & { reload: () => void } {
  const [state, setState] = useState<State<T>>({ loading: true });
  const [tick, setTick] = useState(0);
  const fetcherRef = useRef(fetcher);
  const pollRef = useRef(shouldPoll);
  fetcherRef.current = fetcher;
  pollRef.current = shouldPoll;

  useEffect(() => {
    let cancelled = false;
    let timer: ReturnType<typeof setTimeout> | undefined;

    const run = async () => {
      try {
        const data = await fetcherRef.current();
        if (cancelled) return;
        setState({ data, loading: false });
        if (pollRef.current(data)) timer = setTimeout(run, POLL_MS);
      } catch (e) {
        if (cancelled) return;
        // Keep last data on a failed poll so the table does not blink away.
        setState((s) => ({ data: s.data, error: e as Error, loading: false }));
      }
    };

    setState((s) => ({ data: s.data, loading: s.data === undefined }));
    void run();
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, tick]);

  const reload = useCallback(() => setTick((t) => t + 1), []);
  return { ...state, reload };
}

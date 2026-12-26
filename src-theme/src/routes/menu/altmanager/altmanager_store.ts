import {writable} from "svelte/store";

export const isLoggingIn = writable(false);

let pending = 0;

export function trackLogin<T>(request: Promise<T>): Promise<T> {
    pending++;
    isLoggingIn.set(true);

    return request.finally(() => isLoggingIn.set(--pending > 0));
}

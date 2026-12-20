import {QueryClient} from '@tanstack/react-query';
import i18n from '@/i18n';


export const queryClientInstance = new QueryClient({
    defaultOptions: {
        queries: {
            refetchOnWindowFocus: false,
            retry: 1,
        },
    },
});
// F-13: film titles and plots come back in the request's language; refetch them when the language changes.
i18n.on('languageChanged', () => queryClientInstance.invalidateQueries());

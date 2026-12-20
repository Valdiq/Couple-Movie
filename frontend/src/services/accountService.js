import api from '../api/axios';

// IMP-13 (P7.1): the caller's GDPR rights: a JSON export of all their data and self-serve account deletion.
export const accountService = {
    /** Everything stored about the caller, as a parsed JSON object. */
    exportData: async () => (await api.get('/me/export')).data,
    /** Deletes the caller's account. `email` must repeat the account email (the confirmation step). */
    deleteAccount: async (email) => api.delete('/me', {data: {email}}),
};

/** Saves the export as a .json file in the browser. */
export function downloadJson(data, filename) {
    const url = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], {type: 'application/json'}));
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
}

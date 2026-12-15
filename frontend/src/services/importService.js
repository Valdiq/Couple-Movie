import api from '../api/axios';

// F-04: Letterboxd and IMDb import. Upload for a preview, then confirm with the picks for ambiguous films.
export const importService = {
    preview: async (file) => {
        const form = new FormData();
        form.append('file', file);
        const response = await api.post('/import/preview', form, {headers: {'Content-Type': 'multipart/form-data'}});
        return response.data;
    },
    confirm: async (id, choices) => {
        const response = await api.post(`/import/${id}/confirm`, {choices});
        return response.data;
    },
};

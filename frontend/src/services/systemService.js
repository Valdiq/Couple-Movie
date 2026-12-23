import api from '../api/axios';
import {BACKEND_ORIGIN} from '../api/config';

// Traffic, costs, database use and uptime (admins only). range: HOUR, DAY, WEEK or MONTH.
export const systemService = {
    status: async (range) => (await api.get('/system', {baseURL: `${BACKEND_ORIGIN}/api/admin`, params: {range}})).data,
};

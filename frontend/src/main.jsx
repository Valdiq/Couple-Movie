import React from 'react'
import ReactDOM from 'react-dom/client'
import App from '@/App.jsx'
import '@fontsource-variable/nunito/wght.css'
import '@fontsource-variable/podkova/wght.css'
import '@/index.css'
import '@/i18n'
import {registerServiceWorker} from '@/pwa/register'

ReactDOM.createRoot(document.getElementById('root')).render(
    <App/>
)

// F-05: offline start, push notifications and the update prompt (production builds only).
registerServiceWorker()

import React from "react";
import {Link} from "react-router-dom";
import {Trans} from "react-i18next";

const cls = "text-primary underline underline-offset-2 hover:text-primary/80 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary rounded-sm";

/** IMP-13: a translated sentence with <terms> and <privacy> links to the legal pages. */
export default function LegalTrans({i18nKey, className = "text-xs text-muted-foreground"}) {
    return (
        <p className={className}>
            <Trans ns="legal" i18nKey={i18nKey} components={{
                terms: <Link to="/terms" className={cls}/>,
                privacy: <Link to="/privacy" className={cls}/>,
            }}/>
        </p>
    );
}

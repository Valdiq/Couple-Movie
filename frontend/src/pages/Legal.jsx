import React from "react";
import LegalPage from "@/legal/LegalPage";

// IMP-13 (P7.1): public legal pages, one route each.
export const Privacy = () => <LegalPage doc="privacy"/>;
export const Terms = () => <LegalPage doc="terms"/>;
export const Cookies = () => <LegalPage doc="storage"/>;
export const DataSources = () => <LegalPage doc="sources"/>;

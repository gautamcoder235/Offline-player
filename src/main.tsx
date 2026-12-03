import "@fontsource-variable/inter";
import "./tauriMock";
import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import { ErrorBoundary } from "./components/ErrorBoundary";
import { setupNativeHardening } from "./utils/nativeHardening";

// Initialize native desktop hardening in production
setupNativeHardening();

ReactDOM.createRoot(document.getElementById("root") as HTMLElement).render(
  <React.StrictMode>
    <ErrorBoundary>
      <App />
    </ErrorBoundary>
  </React.StrictMode>,
);

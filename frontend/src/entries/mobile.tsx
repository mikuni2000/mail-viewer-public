import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClientProvider } from '@tanstack/react-query';
import '../styles/globals.css';
import { queryClient } from '../api/queryClient';
import ServiceWorkerRegistrar from '../components/ServiceWorkerRegistrar';
import MobileMailApp from '../pages/MobileMailApp';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <ServiceWorkerRegistrar />
      <MobileMailApp />
    </QueryClientProvider>
  </StrictMode>
);

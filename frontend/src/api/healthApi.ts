import { httpClient } from './httpClient';

export interface ComponentHealth {
  status: string;
  detail: string;
}

export interface HealthStatusResponse {
  service: string;
  status: string;
  timestamp: string;
  components: Record<string, ComponentHealth>;
}

export async function fetchControlPlaneHealth(): Promise<HealthStatusResponse> {
  const response = await httpClient.get<HealthStatusResponse>('/api/v1/health');
  return response.data;
}

import api from '@/api/axios'
import type {
  PlannerParamsRequest,
  PlannerParamsResponse,
  ProjectionResponse,
} from '@/types/planner'

export const plannerApi = {
  async getParams(): Promise<PlannerParamsResponse> {
    const response = await api.get<PlannerParamsResponse>('/planner/params')
    return response.data
  },

  async saveParams(data: PlannerParamsRequest): Promise<PlannerParamsResponse> {
    const response = await api.put<PlannerParamsResponse>('/planner/params', data)
    return response.data
  },

  async calculate(data: PlannerParamsRequest): Promise<ProjectionResponse> {
    const response = await api.post<ProjectionResponse>('/planner/calculate', data)
    return response.data
  },

  async getProjection(): Promise<ProjectionResponse> {
    const response = await api.get<ProjectionResponse>('/planner/projection')
    return response.data
  },
}

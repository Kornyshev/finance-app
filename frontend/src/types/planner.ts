export interface PlannerParamsRequest {
  initialCapital: number
  monthlySavings: number
  expectedReturn: number
  horizonYears: number
}

export interface PlannerParamsResponse {
  id: number
  userId: number
  initialCapital: number
  monthlySavings: number
  expectedReturn: number
  horizonYears: number
  createdAt: string
  updatedAt: string
}

export interface YearlyDataPoint {
  year: number
  capitalStart: number
  contributions: number
  investmentReturn: number
  capitalEnd: number
}

export interface ProjectionResponse {
  dataPoints: YearlyDataPoint[]
}

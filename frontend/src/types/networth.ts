export type AssetCategory = 'DEPOSIT' | 'REAL_ESTATE' | 'VEHICLE' | 'CASH' | 'OTHER'
export type LiabilityCategory = 'MORTGAGE' | 'LOAN' | 'DEBT' | 'OTHER'

export interface AssetRequest {
  name: string
  category: AssetCategory
  value: number
  currency: string
  notes?: string
}

export interface AssetResponse {
  id: number
  name: string
  category: AssetCategory
  value: number
  currency: string
  notes: string | null
  createdAt: string
  updatedAt: string
}

export interface LiabilityRequest {
  name: string
  category: LiabilityCategory
  value: number
  currency: string
  notes?: string
}

export interface LiabilityResponse {
  id: number
  name: string
  category: LiabilityCategory
  value: number
  currency: string
  notes: string | null
  createdAt: string
  updatedAt: string
}

export interface NetWorthSummaryResponse {
  totalAssets: number
  totalLiabilities: number
  netWorth: number
  portfolioValue: number
}

export interface NetWorthSnapshotResponse {
  id: number
  snapshotDate: string
  totalAssets: number
  totalLiabilities: number
  netWorth: number
  portfolioValue: number
  createdAt: string
}

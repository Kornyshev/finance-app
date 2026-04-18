export type InstrumentType = 'STOCK' | 'BOND' | 'ETF'
export type TradeType = 'BUY' | 'SELL'
export type TradeSource = 'MANUAL' | 'CSV_IMPORT'

export interface TradeRequest {
  ticker: string
  instrumentType: InstrumentType
  tradeType: TradeType
  quantity: number
  price: number
  commission?: number
  currency?: string
  tradeDate: string
  notes?: string
}

export interface TradeResponse {
  id: number
  ticker: string
  instrumentType: InstrumentType
  tradeType: TradeType
  quantity: number
  price: number
  commission: number
  currency: string
  tradeDate: string
  source: TradeSource
  notes: string | null
  createdAt: string
  updatedAt: string
}

export interface PortfolioPositionResponse {
  ticker: string
  instrumentName: string | null
  instrumentType: InstrumentType
  totalQuantity: number
  averagePrice: number
  totalInvested: number
  currentPrice: number | null
  currentValue: number | null
  unrealizedPnl: number | null
  unrealizedPnlPercent: number | null
  priceUpdatedAt: string | null
  recalculatedAt: string | null
}

export interface PortfolioSummaryResponse {
  totalValue: number | null
  totalInvested: number
  unrealizedPnl: number | null
  unrealizedPnlPercent: number | null
  numberOfPositions: number
}

export interface AllocationItem {
  instrumentType: InstrumentType
  value: number
  percent: number
  positionCount: number
}

export interface AllocationResponse {
  items: AllocationItem[]
  totalValue: number
}

export interface PnlItem {
  ticker: string
  instrumentName: string | null
  unrealizedPnl: number | null
  unrealizedPnlPercent: number | null
  currentValue: number | null
  totalInvested: number
}

export interface PnlResponse {
  items: PnlItem[]
  totalPnl: number
}

export interface ImportResultResponse {
  imported: number
  skipped: number
  duplicates: number
  errors: string[] | null
}

export interface PageResponse<T> {
  content: T[]
  totalElements: number
  totalPages: number
  number: number
  size: number
}

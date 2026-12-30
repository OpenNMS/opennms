export type MibDirectory = 'pending' | 'compiled'

export interface MibFileInfo {
  name: string
  size: number
  lastModified: number
}

export interface MibFilesResponse {
  pending: MibFileInfo[]
  compiled: MibFileInfo[]
}

export interface MibUploadFileResult {
  file: string
  error?: string
}

export interface MibUploadResponse {
  success: MibUploadFileResult[]
  errors: MibUploadFileResult[]
}

export interface MibParseResult {
  success: boolean
  mibName?: string
  errors?: string
  missingDependencies?: string[]
  pendingDependencies?: string[]
}

export interface MibCompileResult extends MibParseResult {
  targetFile?: string
}

export interface MibCompileConflict {
  mibName: string
  targetFile: string
  error?: string
}

export interface MibEventsPreview extends MibParseResult {
  ueiBase?: string
  eventCount?: number
  suggestedFileName?: string
  eventsXml?: string
  /**
   * generated UEIs mapped to the conflicting definitions of other event sources: first those that define the
   * same UEI, then those that match the same traps under another UEI, in evaluation order
   */
  conflicts?: Record<string, MibEventSource[]>
}

/** an event source with a definition that conflicts with a generated one */
export interface MibEventSource {
  name: string
  /** whether the source has an enabled definition of the UEI in the database; disabled definitions are not loaded */
  enabled: boolean
  /** the UEI of the existing definition: the generated UEI itself, or another UEI that matches the same traps */
  uei?: string
  /** the existing definition also needs varbinds, a host or a community, for example, so it matches only some traps */
  partial?: boolean
  /** the priority of the existing definition, 0 for none; OpenNMS tries one with a priority before all sources */
  priority?: number
}

/** a generated UEI and the conflicting definitions of other event sources */
export interface MibEventConflict {
  uei: string
  sources: MibEventSource[]
}

export interface MibDataCollectionPreview extends MibParseResult {
  groupCount?: number
  suggestedFileName?: string
  dataCollectionXml?: string
}

export interface MibGraphTemplatesResult extends MibParseResult {
  graphCount?: number
  fileName?: string
  content?: string
  written?: boolean
}

export type UploadMibFileType = {
  file: File
  isValid: boolean
  errors: string[]
  isDuplicate: boolean
}

export interface MibCompilerStoreState {
  pendingFiles: MibFileInfo[]
  compiledFiles: MibFileInfo[]
  isLoading: boolean
}

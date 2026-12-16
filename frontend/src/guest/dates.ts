export const iso = (date: Date) => date.toISOString().slice(0, 10)
export const add = (day: string, n: number) => iso(new Date(Date.parse(day) + n * 86400000))
export const nights = (a: string, b: string) => (Date.parse(b) - Date.parse(a)) / 86400000
export const md = (day: string) => Number(day.slice(5, 7)) + '月' + Number(day.slice(8, 10)) + '日'
export const week = (day: string) => '周' + '日一二三四五六'[new Date(day).getUTCDay()]
export const time = (value?: string) => value?.replace('T', ' ').slice(0, 16)

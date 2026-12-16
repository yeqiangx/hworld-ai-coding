// 栖序 QIXU · 双端接口约定 v1。基础路径 /api，JSON 直出，不包 data；错误 4xx/5xx {message:string}。
// 登录后请求 Authorization: Bearer <token>。时间均为 Asia/Shanghai，日期 YYYY-MM-DD，时间戳 YYYY-MM-DDTHH:mm:ss，无时区后缀。金额整数元。id 均为 string。
// 住客账号 guest1~guest5（星、银、玫瑰金、金、铂金），前台 desk1~desk3，分别对应酒店 1~3。统一虚构样例密码 Stay2026!，仅本地示例。
// GET /api/meta 匿名可用。POST /api/login {username,password,role} -> {token:string,user:User}。GET /api/me -> User。POST /api/logout -> {ok:true}
export type Role='GUEST'|'STAFF'
export interface User {username:string; role:Role; name:string; phone:string; level?:string; hotelId?:string; hotelName?:string}
export interface Meta {now:string; cities:string[]}
export interface Settings {checkIn:string;checkOut:string;hold:string;lateHours:number;cutoff:string;version:number} // 所有时刻 HH:mm，cutoff次日
export interface Terms {checkInAt:string;checkOutAt:string;holdUntil:string;deadline:string;level:string;reason:string}
export interface RoomType {id:string;name:string;area:number;bed:string;price:number;available:number}
export interface Hotel {id:string;name:string;city:string;address:string;description:string;tagline:string;settings:Settings;terms:Terms;types:RoomType[]}
// GET /api/hotels?start=&end=&city=&q=&other=false -> Hotel[]，start/end 必填，城市和关键字可选。查询详情可拉全列表找 id。登录可选。
// POST /api/orders {typeId,start,end,other,guestName,guestPhone,requestId,price,holdUntil,checkInAt,checkOutAt,deadline} -> Order
export type Booking = Pick<Terms,'holdUntil'|'checkInAt'|'checkOutAt'|'deadline'> & {
 typeId:string; start:string; end:string; other:boolean; guestName:string; guestPhone:string; requestId:string; price:number
}
// GET /api/orders/by-request/{requestId} -> Order 仅预订人可按自己发起的编号找回订单，未查到返回 404
// requestId 为幂等键，同一次提交重试保持。晚单保留时长按分钟精度报价，若跨分钟须重新确认；返回409。房型id全局唯一。
// GET /api/orders -> Order[] 取有权查看的全部订单，本地数据量有限，前端过滤；GET /api/orders/{id} -> Order
export type State='RESERVED'|'CHECKED_IN'|'COMPLETED'|'CANCELLED'|'NO_SHOW'
export interface Order extends Terms {
 id:string; hotelId:string;hotelName:string;typeId:string;typeName:string;start:string;end:string;price:number;total:number;
 bookerName:string;bookerPhone:string;guestName:string;guestPhone:string;other:boolean;status:State;overdue:boolean;waiting:boolean;
 createdAt:string;roomNo?:string;arrivedAt?:string;arrivalReason?:string;checkedInAt?:string;checkedOutAt?:string;cancelledAt?:string;cancelReason?:string
}
// POST /api/orders/{id}/cancel 住客主动取消传 {}，前台传 DeskCancellation。过时意图返回 409。
// 员工手写的到店与取消备注仅对本店员工可见。住客只收到公开的取消说明。
export interface DeskCancellation {intent:'NO_ARRIVAL'|'GUEST_GAVE_UP'; reason:string}
// 以下仅前台，均限本店。POST /api/orders/{id}/extend {holdUntil:string} -> Order
// POST /api/orders/{id}/check-in {roomNo:string,verified:boolean,guestName:string} -> Order
// POST /api/orders/{id}/wait {verified:boolean,guestName:string,reason:string} -> Order
// POST /api/orders/{id}/check-out {} -> Order
// GET /api/orders/{id}/rooms -> string[] 可交付房号，未到时间等返回空列表
// GET /api/board -> Board (orders 含本店全部订单, days 7 个日期字符串, daily 每个房型7行, 当日可售之和用第一日daily)
// POST /api/rooms/{roomNo}/clean {version:number} -> {ok:true}。PUT /api/settings Settings -> Settings
// 设置保存须携带原 version。成功返回递增的 version，过时提交返回 409，重新加载后再核对。
export interface Room {roomNo:string;floor:number;typeId:string;typeName:string;status:'CLEAN'|'OCCUPIED'|'DIRTY';version:number}
export interface Daily {date:string;typeId:string;unassigned:number;available:number}
export interface Board {now:string;hotelId:string;hotelName:string;settings:Settings;rooms:Room[];orders:Order[];days:string[];daily:Daily[]}
// 预置 1 上海「栖序·外滩里」2 上海「栖序·静安庭」3 杭州「栖序·西湖畔」；客房价格示例259、329、459元。level 使用中文“星”“银”“玫瑰金”“金”“铂金”，无权益用“门店标准”。
// 图片由前端依据酒店id和types数组顺序映射，无需后端返回。错误 message 用可直接展示的中文。

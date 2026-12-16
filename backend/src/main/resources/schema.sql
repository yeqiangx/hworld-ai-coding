create table if not exists hotels (
 id varchar(16) primary key, name varchar not null, city varchar not null,
 address varchar not null, description varchar not null, tagline varchar not null
);
create table if not exists settings (
 hotel_id varchar primary key references hotels(id), check_in time not null, check_out time not null,
 hold_at time not null, late_hours int not null check(late_hours>0), cutoff time not null,
 check (hold_at>check_in)
);
alter table settings add column if not exists version int default 0 not null;
create table if not exists room_types (
 id varchar primary key, hotel_id varchar not null references hotels(id),
 name varchar not null, area int not null, bed varchar not null, price int not null check(price>0),
 unique(hotel_id,id)
);
create table if not exists rooms (
 hotel_id varchar not null, room_no varchar not null, type_id varchar not null, floor_no int not null,
 status varchar not null check(status in ('CLEAN','DIRTY','OCCUPIED')), version int not null,
 primary key(hotel_id,room_no), unique(hotel_id,type_id,room_no),
 foreign key(hotel_id,type_id) references room_types(hotel_id,id)
);
create table if not exists orders (
 id varchar primary key, hotel_id varchar not null, type_id varchar not null, room_no varchar not null,
 booker varchar not null, request_id varchar(128), request_snapshot varchar,
 start_date date not null, end_date date not null, price int not null, total int not null,
 booker_name varchar not null, booker_phone varchar not null, guest_name varchar not null,
 guest_phone varchar not null, for_other boolean not null,
 status varchar not null check(status in ('RESERVED','CHECKED_IN','COMPLETED','CANCELLED','NO_SHOW')),
 created_at timestamp not null, arrived_at timestamp, arrival_reason varchar,
 checked_in_at timestamp, checked_out_at timestamp, cancelled_at timestamp, cancel_reason varchar,
 check_in_at timestamp not null, check_out_at timestamp not null, hold_until timestamp not null,
 deadline timestamp not null, member_level varchar not null, benefit_reason varchar not null,
 rules_snapshot varchar not null,
 check(start_date<end_date and check_in_at<deadline and hold_until<=deadline and deadline<=check_out_at),
 unique(booker,request_id), foreign key(hotel_id,type_id,room_no) references rooms(hotel_id,type_id,room_no)
);
create index if not exists room_calendar on orders(hotel_id,room_no,start_date,end_date);
alter table orders add column if not exists cancel_intent varchar(32);
create index if not exists store_arrivals on orders(hotel_id,start_date,status);
create index if not exists expiration on orders(status,deadline,hotel_id);
create table if not exists cleanings (
 hotel_id varchar not null, room_no varchar not null, version int not null,
 employee varchar not null, cleaned_at timestamp not null,
 primary key(hotel_id,room_no,version), foreign key(hotel_id,room_no) references rooms(hotel_id,room_no)
);
package com.extr.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.extr.domain.user.User;
import com.extr.persistence.UserMapper;
import com.extr.util.Page;

/**
 * @author Ocelot
 * @date 2014年6月8日 下午8:21:31
 */
@Service
public class UserServiceImpl implements UserService {

	@Autowired
	public UserMapper userMapper;

	@Autowired
	private com.extr.security.AccountSessions accountSessions;

	@Autowired
	private DepartmentService departments;

	@Override
	@Transactional
	public int addUser(User user) {
		user.setDepartment(departments.validateForWrite(user.getDepartment()));
		try {
			int userId = -1;
			userMapper.insertUser(user);
			userId = user.getId();
			userMapper.grantUserRole(userId, 3);
			
			return userId;
		} catch (Exception e) {
			if(e.getClass().getName().equals("org.springframework.dao.DuplicateKeyException"))
				throw new RuntimeException("duplicate-username");
			else 
				throw new RuntimeException(e.getMessage());
		}
	}
	
	@Override
	@Transactional
	public int addAdmin(User user) {
		user.setDepartment(departments.validateForWrite(user.getDepartment()));
		try {
			int userId = -1;
			userMapper.insertUser(user);
			userId = user.getId();
			userMapper.grantUserRole(userId, 1);
			
			return userId;
		} catch (Exception e) {
			if(e.getClass().getName().equals("org.springframework.dao.DuplicateKeyException"))
				throw new RuntimeException("duplicate-username");
			else 
				throw new RuntimeException(e.getMessage());
		}
	}

	@Override
	public List<User> getUserListByRoleId(int roleId, Page<User> page, String search, String department, boolean unassigned) {
		return userMapper.getUserListByRoleId(roleId, page, search, department, unassigned);
	}

	@Override
	@Transactional
	public void updateUser(User user, String oldPassword) {
		if (user.getDepartment() != null) user.setDepartment(departments.validateForWrite(user.getDepartment()));
		userMapper.updateUser(user, oldPassword);
	}

	@Override
	public User getUserById(int user_id) {
		// TODO Auto-generated method stub
		return userMapper.getUserById(user_id);
	}

	@Override
	@Transactional
	public void disableUser(int user_id) {
		User update = new User();
		update.setId(user_id);
		update.setEnabled("0");
		userMapper.updateUser(update, null);
		accountSessions.revoke(user_id);
	}

	

}
